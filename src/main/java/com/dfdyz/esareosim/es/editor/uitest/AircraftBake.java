package com.dfdyz.esareosim.es.editor.uitest;

import com.dfdyz.esareosim.ESAerodynamicsSim;
import com.dfdyz.esareosim.es.component.AerodynamicSurfaceComponent;
import com.dfdyz.esareosim.es.component.FlightComponent;
import com.dfdyz.esareosim.es.component.FlightInputComponent;
import com.dfdyz.esareosim.es.component.FlightRig;
import com.dfdyz.esareosim.es.component.SeatComponent;
import com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionEnabled;
import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.gui.editor.importer.*;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import com.lowdragmc.entitystudio.runtime.asset.AssetFolders;
import com.lowdragmc.entitystudio.runtime.camera.*;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.input.*;
import com.lowdragmc.entitystudio.runtime.input.modifiers.NegateModifier;
import com.lowdragmc.entitystudio.runtime.input.triggers.PressedTrigger;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.*;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.*;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import org.joml.Vector3f;

@LDLRegisterClient(name = "j10c_bake", group = "aircraft_authoring", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public final class AircraftBake implements UIScenario {
    @Override
    public void configure(ScenarioOptions options) {
        options.requiresWorld(true);
    }

    @Override
    public void define(ScenarioBuilder scenario) {
        scenario.step("Import the display rig and author the flight prefab", context -> {
            String namespace = ESAerodynamicsSim.MODID;
            if (System.getProperty("ldlib2.assets." + namespace) == null) throw new IllegalStateException("Run -PuiTest=j10c_bake");
            var source = new SourceModel("j10c.glb", FlightComponent.SOURCE,
                    ImportSettings.DEFAULT.facingAuthoredForward().withRootMotion(false).withDefaultLoop(false), namespace);
            var resource = SourceModelResource.INSTANCE;
            var tag = (CompoundTag) resource.serializeResource(source, RegistryAccess.EMPTY);
            context.check("Source entry", AssetFile.write(AssetFolders.fileAt(namespace + "/j10c.es_source.nbt"), resource.getName(), tag));
            var issues = SourceCache.ensureParsed(source);
            ESAerodynamicsSim.LOGGER.info("J10C import: {} {}", issues, SourceCache.contentsOf(source));
            AssetLookup.invalidate();
            var model = PrefabBuilder.instantiate(new ESObject("Import"), source, false);
            if (model == null) throw new IllegalStateException(issues.toString());
            model.setParent(null, false);
            model.getComponentInChildren(MeshRendererBase.class).setMaterials(new String[]{
                    AircraftMaterials.reference(0), AircraftMaterials.reference(1), AircraftMaterials.reference(2)});
            model.transform().localPosition(0, 0.01534355f, 0);
            var animation = model.getComponent(AnimationComponent.class);
            animation.pause();
            var root = new ESObject("J-10C");
            root.addChild(model);
            var rigid = root.addComponent(new RigidBodyComponent());
            rigid.setSimulatePhysics(true);
            rigid.setEnableGravity(false);
            rigid.setMassOverrideInKg(250, true);
            rigid.setLinearDamping(0.015f);
            rigid.setAngularDamping(1.6f);
            rigid.setUseCCD(true);
            collider(root, EsShape.capsule(0.85f, 5.1f), 0, 2.1f, 1.7f).rotationDegrees().x = 90;
            collider(root, EsShape.box(5.1f, 0.25f, 1.6f), 0, 1.6f, 3.3f);
            collider(root, EsShape.box(2, 0.25f, 2), 0, 1.6f, 1.3f).rotationDegrees().y = 45;
            collider(root, EsShape.capsule(0.75f, 2.05f), 0, 2.3f, -5.5f).rotationDegrees().x = 84.7f;
            collider(root, EsShape.box(0.2f, 2.15f, 1.45f), 0, 4, 6.5f).rotationDegrees().x = 30;
            var seat = child(root, "Pilot", 0, 2.0453436f, -4.48f);
            root.addComponent(new FlightInputComponent());
            var shape = root.addComponent(new BodyShapeComponent());
            shape.shapes().clear();
            shape.standing(0, 0, 2.1f);
            var eyes = child(seat, "Eyes", 0, 1.06f, 0.18f).addComponent(new CameraComponent());
            eyes.pitchMin = -85;
            eyes.pitchMax = 85;
            eyes.anchor = CameraAnchor.OBJECT;
            eyes.perspective = PerspectiveFilter.FIRST_PERSON;
            eyes.vanillaHands = VanillaHands.NONE;
            var boom = child(root, "Boom", 0, 2.275344f, 0);
            var arm = boom.addComponent(new SpringArmComponent());
            arm.rotationLagSpeed = 2f;
            arm.targetArmLength = 18;
            arm.inheritRoll = true;
            var chase = child(boom, "Chase", 0, 0, 0).addComponent(new CameraComponent());
            chase.pitchMin = -85;
            chase.pitchMax = 85;
            chase.perspective = PerspectiveFilter.THIRD_PERSON;
            root.addComponent(new InputContextComponent()).setContextRef(controls());
            var door = child(root, "Exit", 3.4f, 0.27534354f, -4);
            var entry = child(root, "PilotEntry", 0, 2.05f, -2.4f);
            var interaction = entry.addComponent(new ColliderComponent());
            EsShape.capsule(0.81f, 1.1f).scaled(1, interaction.shape());
            interaction.offset().set(0, 0.8f, -2);
            interaction.rotationDegrees().x = 87;
            interaction.setCollisionEnabled(CollisionEnabled.QUERY_ONLY);
            interaction.setObjectType(CollisionChannels.BODY_ID);
            interaction.setResponseToAll(ChannelResponse.IGNORE);
            interaction.setResponse(CollisionChannels.VANILLA_AIM_ID, ChannelResponse.BLOCK);
            var entrySettings = interaction.serialize();
            entrySettings.putBoolean("contributeToMass", false);
            interaction.deserialize(entrySettings);
            var aero = child(root, "AreoModel", 0, 1.9753436f, 0);
            for (int side : new int[]{1, -1}) {
                String name = side > 0 ? "Right" : "Left";
                surface(aero, rigid, name, side * 1.8f, -0.4317922f, 1.5790546f, 2, 5, false);
                surface(aero, rigid, name + "-Edge", side * 3.8f, -0.4317922f, 3.0832326f, 2, 2, false);
                surface(aero, rigid, name + "-BACK", side > 0 ? 2.9219174f : -2.9219f,
                        -0.43179214f, 4.4583035f, 4.1f, 0.7f, false).baseDrag = 0;
            }
            surface(aero, rigid, "ForeLeft", -1.5f, 0.47497192f, -2.2773592f, 1.8f, 2, false).damping = 1.05f;
            surface(aero, rigid, "ForeRight", 1.5f, 0.47497192f, -2.2773592f, 1.8f, 2, false).damping = 1.05f;
            var fuselage = surface(aero, rigid, "Body", 0, 0, 0, 1, 13.7f, true);
            fuselage.stallAngle = 20;
            fuselage.damping = 0.05f;
            surface(aero, rigid, "Fin", 0, 0.5824863f, 6.0817323f, 2.6f, 2.4f, true);
            var gear = child(root, "LandingGear", 0, 0, 0);
            var nose = child(gear, "Nose", 0, 0.211774f, -3.225845f);
            collider(nose, EsShape.box(0.21f, 0.2f, 0.21f), 0, 0, 0);
            collider(nose, EsShape.box(0.07f, 0.47f, 0.07f), 0, 0.56f, 0.04f);
            for (int side : new int[]{-1, 1}) {
                var main = child(gear, side < 0 ? "MainLeft" : "MainRight", side * 1.214865f, 0.324101f, 1.565161f);
                collider(main, EsShape.box(0.13f, 0.31f, 0.32f), 0, 0, 0);
                collider(main, EsShape.box(0.08f, 0.6f, 0.08f), -side * 0.35f, 0.57f, -0.02f)
                        .rotationDegrees().z = side * 31;
            }
            var flight = root.addComponent(new FlightComponent());
            flight.boundary = 15;
            flight.alphaLimit = 25;
            flight.slewRate = 120;
            flight.canardLimit = 35;
            flight.thrustAcceleration = 25;
            flight.pitchKp = 3;
            flight.pitchKi = 0.3f;
            flight.pitchKd = 0.18f;
            flight.pitchFilterMs = 20;
            flight.yawKp = 4;
            flight.yawKi = 0.4f;
            flight.yawKd = 0.24f;
            flight.yawFilterMs = 50;
            flight.rollKp = 2;
            flight.rollKi = 0.2f;
            flight.rollKd = 0.12f;
            flight.rollFilterMs = 120;
            flight.mousePitchRate = flight.keyboardPitchRate = 1.25f;
            flight.mouseRollRate = flight.keyboardRollRate = 1.75f;
            flight.mouseYawRate = 0.9f;
            flight.keyboardYawRate = 1.2f;
            flight.mousePitchGain = 6;
            flight.mouseYawGain = 4.6f;
            flight.mouseRollGain = 4;
            flight.landingGear.set(gear);
            var pilot = seat.addComponent(new SeatComponent());
            pilot.exit.set(door);
            pilot.turnLookWithBody = false;
            flight.bindAircraft(rigid, panel(root, "Left-BACK"), panel(root, "Right-BACK"), panel(root, "ForeLeft"),
                    panel(root, "ForeRight"), panel(root, "Fin"));
            root.addComponent(new FlightRig()).bind(flight, animation);
            ExhaustBake.write();
            exhaust(root, "burner", 7.37f);
            exhaust(root, "afterburner", 7.58f);
            context.check("Save ES aircraft", PrefabLoader.write(FlightComponent.ID, root));
        });
    }

    private static void exhaust(ESObject root, String name, float aft) {
        var anchor = child(root, name, 0, 1.974f, aft);
        var player = anchor.addComponent(new com.lowdragmc.entitystudio.client.fx.PhotonFxPlayerComponent());
        player.setPlayOnEnable(false);
        player.setAttached(true);
        player.setLoop(true);
        player.setFx(ESAerodynamicsSim.MODID + ":" + name);
    }

    private static AerodynamicSurfaceComponent panel(ESObject root, String name) {
        return root.findByName(name).getComponent(AerodynamicSurfaceComponent.class);
    }

    private static String controls() {
        var context = new InputContextDef().priority(20);
        axis(context, "pitch", KeySpec.vanilla("key.forward"), KeySpec.vanilla("key.back"));
        axis(context, "roll", KeySpec.vanilla("key.left"), KeySpec.vanilla("key.right"));
        axis(context, "yaw", KeySpec.raw("key.keyboard.q"), KeySpec.raw("key.keyboard.e"));
        axis(context, "horizontal", KeySpec.axis(KeyCatalogue.MOUSE_X), null);
        axis(context, "vertical", KeySpec.axis(KeyCatalogue.MOUSE_Y), null);
        axis(context, "throttle", KeySpec.axis(FlightInputComponent.WHEEL), null);
        toggle(context, "gear", "g");
        toggle(context, "canopy", "c");
        toggle(context, "brake", "b");
        return write("flight", "es_input_context", InputCodecs.writeContext(context));
    }

    private static void axis(InputContextDef context, String name, KeySpec positive, KeySpec negative) {
        var action = new InputActionDef().valueType(InputValueType.AXIS1).accumulation(ActionAccumulation.CUMULATIVE);
        var ref = write(name, "es_input_action", InputCodecs.writeAction(action));
        context.bind(new InputBinding(positive, new InputMappingDef(ref)));
        if (negative != null) context.bind(new InputBinding(negative, new InputMappingDef(ref).modifier(new NegateModifier())));
    }

    private static void toggle(InputContextDef context, String name, String key) {
        var ref = write(name, "es_input_action", InputCodecs.writeAction(new InputActionDef().trigger(new PressedTrigger())));
        context.bind(new InputBinding(KeySpec.raw("key.keyboard." + key), new InputMappingDef(ref)));
    }

    private static String write(String name, String type, CompoundTag tag) {
        var file = AssetFolders.fileAt(ESAerodynamicsSim.MODID + "/input/" + name + "." + type + ".nbt");
        if (!AssetFile.write(file, type, tag)) throw new IllegalStateException("Cannot save " + file);
        AssetLookup.invalidate();
        return AssetFile.refFor(file);
    }

    private static ESObject child(ESObject parent, String name, float lateral, float height, float aft) {
        var child = new ESObject(name);
        child.transform().localPosition(lateral, height, aft);
        parent.addChild(child);
        return child;
    }

    private static AerodynamicSurfaceComponent surface(ESObject root, RigidBodyComponent rigid, String name,
            float lateral, float height, float aft, float span, float chord, boolean vertical) {
        var panel = child(root, name, lateral, height, aft);
        panel.transform().localRotation(vertical ? new org.joml.Quaternionf(0.70710677f, -0.70710677f, 0, 0)
                : new org.joml.Quaternionf(0, 1, 0, 0));
        var surface = panel.addComponent(new AerodynamicSurfaceComponent());
        surface.span = span;
        surface.chord = chord;
        surface.setHolder(rigid);
        return surface;
    }

    private static ColliderComponent collider(ESObject root, EsShape shape, float lateral, float height, float aft) {
        var collider = ColliderComponent.withProfile(CollisionProfiles.PHYSICS_ACTOR, shape, false);
        collider.offset().set(lateral, height, aft);
        collider.setResponse(CollisionChannels.BODY_ID, ChannelResponse.IGNORE);
        return root.addComponent(collider);
    }
}
