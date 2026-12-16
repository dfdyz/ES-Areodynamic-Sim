package com.dfdyz.esareosim.es.component;

import com.dfdyz.esareosim.ESAerodynamicsSim;
import com.lowdragmc.entitystudio.core.movement.ModeTable;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.runtime.movement.*;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.MassData;
import java.util.ArrayList;
import java.util.List;
import com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.Rideable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.*;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.commands.Commands;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.event.entity.EntityEvent;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

@ScriptClass(category = "es_movement")
public final class FlightComponent extends MovementComponent {
    public static final String SOURCE = "96c4ac21-a117-43b0-a4c4-184229be350a";
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(ESAerodynamicsSim.MODID, "j10c");
    private static final String TYPE = ESAerodynamicsSim.MODID + ":flight";
    private transient ESObject gearGroup;
    private static final float GEAR_TRAVEL_SECONDS = 3f;
    private transient List<AerodynamicSurfaceComponent> airfoils = List.of();
    private transient RigidBodyComponent rigid;
    private transient AerodynamicSurfaceComponent left, right, foreLeft, foreRight, fin;
    private transient int epoch = -1;
    @Configurable(name = "es_areo_sim.flight.gearGroup")
    public ESObjectRef landingGear = new ESObjectRef();
    @Configurable(name = "es_areo_sim.flight.strutHeight")
    public float strutHeight = 1.9753436f;
    @Configurable(name = "es_areo_sim.holder") @ESComponentRefType(RigidBodyComponent.class)
    private ESComponentRef bodyRef = new ESComponentRef();
    @Configurable(name = "es_areo_sim.flight.left") @ESComponentRefType(AerodynamicSurfaceComponent.class)
    private ESComponentRef leftRef = new ESComponentRef();
    @Configurable(name = "es_areo_sim.flight.right") @ESComponentRefType(AerodynamicSurfaceComponent.class)
    private ESComponentRef rightRef = new ESComponentRef();
    @Configurable(name = "es_areo_sim.flight.fore_left") @ESComponentRefType(AerodynamicSurfaceComponent.class)
    private ESComponentRef foreLeftRef = new ESComponentRef();
    @Configurable(name = "es_areo_sim.flight.fore_right") @ESComponentRefType(AerodynamicSurfaceComponent.class)
    private ESComponentRef foreRightRef = new ESComponentRef();
    @Configurable(name = "es_areo_sim.flight.fin") @ESComponentRefType(AerodynamicSurfaceComponent.class)
    private ESComponentRef finRef = new ESComponentRef();
    private final transient HeadingControl control = new HeadingControl();
    private final transient MassData mass = new MassData();

    public FlightComponent() {
        setRigidBodies(RigidBodyInteraction.PHYSICS);
    }

    @Configurable(name = "es_areo_sim.flight.boundary")
    @ConfigNumber(range = {0, 80})
    public float boundary = 10;

    @Configurable(name = "es_areo_sim.flight.auto_level_threshold")
    @ConfigNumber(range = {0, 30})
    public float autoLevelThreshold = 3;

    @Configurable(name = "es_areo_sim.flight.lead")
    @ConfigNumber(range = {1, 90})
    public float lead = 35;

    @Configurable(name = "es_areo_sim.flight.alpha")
    @ConfigNumber(range = {5, 45})
    public float alphaLimit = 20;

    @Configurable(name = "es_areo_sim.flight.load")
    @ConfigNumber(range = {2, 20})
    public float loadLimit = 20;

    @Configurable(name = "es_areo_sim.flight.slew")
    @ConfigNumber(range = {1, 360})
    public float slewRate = 90;

    @Configurable(name = "es_areo_sim.flight.pitch_kp") @ConfigNumber(range = {0, 20})
    public float pitchKp = 2.4f;
    @Configurable(name = "es_areo_sim.flight.pitch_ki") @ConfigNumber(range = {0, 20})
    public float pitchKi = 0.6f;
    @Configurable(name = "es_areo_sim.flight.pitch_kd") @ConfigNumber(range = {0, 2})
    public float pitchKd = 0.06f;
    @Configurable(name = "es_areo_sim.flight.yaw_kp") @ConfigNumber(range = {0, 20})
    public float yawKp = 3.2f;
    @Configurable(name = "es_areo_sim.flight.yaw_ki") @ConfigNumber(range = {0, 20})
    public float yawKi = 0.8f;
    @Configurable(name = "es_areo_sim.flight.yaw_kd") @ConfigNumber(range = {0, 2})
    public float yawKd = 0.08f;
    @Configurable(name = "es_areo_sim.flight.roll_kp") @ConfigNumber(range = {0, 20})
    public float rollKp = 1.6f;
    @Configurable(name = "es_areo_sim.flight.roll_ki") @ConfigNumber(range = {0, 20})
    public float rollKi = 0.4f;
    @Configurable(name = "es_areo_sim.flight.roll_kd") @ConfigNumber(range = {0, 2})
    public float rollKd = 0.04f;
    @Configurable(name = "es_areo_sim.flight.pitch_filter") @ConfigNumber(range = {0, 500})
    public float pitchFilterMs = 55;
    @Configurable(name = "es_areo_sim.flight.yaw_filter") @ConfigNumber(range = {0, 500})
    public float yawFilterMs = 55;
    @Configurable(name = "es_areo_sim.flight.roll_filter") @ConfigNumber(range = {0, 500})
    public float rollFilterMs = 120;

    @Configurable(name = "es_areo_sim.flight.wheel")
    @ConfigNumber(range = {0.1, 25})
    public float wheelSensitivity = 5;

    @Configurable(name = "es_areo_sim.flight.wing_limit") @ConfigNumber(range = {1, 35})
    public float wingLimit = 15;
    @Configurable(name = "es_areo_sim.flight.canard_limit") @ConfigNumber(range = {1, 35})
    public float canardLimit = 30;
    @Configurable(name = "es_areo_sim.flight.rudder_limit") @ConfigNumber(range = {1, 35})
    public float rudderLimit = 15;
    @Configurable(name = "es_areo_sim.flight.mouse_pitch_rate") @ConfigNumber(range = {0, 10}) public float mousePitchRate = 0.75f;
    @Configurable(name = "es_areo_sim.flight.mouse_yaw_rate") @ConfigNumber(range = {0, 10}) public float mouseYawRate = 0.5f;
    @Configurable(name = "es_areo_sim.flight.mouse_roll_rate") @ConfigNumber(range = {0, 10}) public float mouseRollRate = 1.15f;
    @Configurable(name = "es_areo_sim.flight.mouse_pitch_gain") @ConfigNumber(range = {0, 20}) public float mousePitchGain = 4.4f;
    @Configurable(name = "es_areo_sim.flight.mouse_yaw_gain") @ConfigNumber(range = {0, 20}) public float mouseYawGain = 3.2f;
    @Configurable(name = "es_areo_sim.flight.mouse_roll_gain") @ConfigNumber(range = {0, 20}) public float mouseRollGain = 2.2f;
    @Configurable(name = "es_areo_sim.flight.keyboard_pitch_rate") @ConfigNumber(range = {0, 10}) public float keyboardPitchRate = 0.75f;
    @Configurable(name = "es_areo_sim.flight.keyboard_yaw_rate") @ConfigNumber(range = {0, 10}) public float keyboardYawRate = 0.5f;
    @Configurable(name = "es_areo_sim.flight.keyboard_roll_rate") @ConfigNumber(range = {0, 10}) public float keyboardRollRate = 1.15f;
    @Configurable(name = "es_areo_sim.flight.thrust") @ConfigNumber(range = {0, 100})
    public float thrustAcceleration = 20;
    @Configurable(name = "es_areo_sim.flight.boost") @ConfigNumber(range = {0, 100})
    public float boostAcceleration = 5;
    @Configurable(name = "es_areo_sim.flight.gravity") @ConfigNumber(range = {0, 50})
    public float gravity = 9.81f;
    @Configurable(name = "es_areo_sim.flight.spring") @ConfigNumber(range = {0, 100})
    public float spring = 16.35f;
    @Configurable(name = "es_areo_sim.flight.damper") @ConfigNumber(range = {0, 20})
    public float damper = 3.2f;
    @Configurable(name = "es_areo_sim.flight.struts")
    public Vector3f struts = new Vector3f(1.214865f, 1.565161f, -3.225845f);
    @Configurable(name = "es_areo_sim.flight.reach") @ConfigNumber(range = {0.1, 12})
    public float reach = 2.16f;

    public static void register() {
        java.util.Objects.requireNonNull(FlightIntent.TYPE);
        java.util.Objects.requireNonNull(FlightState.TYPE);
        ESComponents.register(ESComponentType.of(SeatComponent.TYPE, SeatComponent::new)
                .displayName("es_areo_sim.flight.seat").category(ESComponentType.MOVEMENT).disallowMultiple());
        NeoForge.EVENT_BUS.addListener(EntityEvent.Size.class, event -> {
            var entity = event.getEntity();
            if (!(entity instanceof com.lowdragmc.entitystudio.runtime.entity.StudioEntity studio) || !entity.isAddedToLevel() || !ID.equals(studio.prefabRef())) return;
            var shape = ESEntityRuntime.find(entity, BodyShapeComponent.class);
            if (shape != null) event.setNewSize(event.getNewSize().withEyeHeight(shape.standing().eyeHeight));
        });
        ESComponents.register(PlayerInputComponent.declare(FlightInputComponent.TYPE, FlightInputComponent::new)
                .displayName("es_areo_sim.flight.input"));
        ESComponents.register(ESComponentType.of(FlightRig.TYPE, FlightRig::new).displayName("es_areo_sim.flight.rig")
                .category(ESComponentType.ANIMATION).disallowMultiple());
        ESComponents.register(ESComponentType.of(TYPE, FlightComponent::new).displayName("es_areo_sim.flight.controller")
                .category(ESComponentType.MOVEMENT).disallowMultiple());
        NeoForge.EVENT_BUS.addListener(RegisterCommandsEvent.class, event -> event.getDispatcher().register(
                Commands.literal("j10c").requires(source -> source.hasPermission(2)).executes(command -> {
                    var player = command.getSource().getPlayerOrException();
                    if (player.isPassenger()) return 0;
                    var rotation = new Quaternionf().rotationY((float) -Math.toRadians(player.getYRot()));
                    var forward = rotation.transformUnitPositiveZ(new Vector3f());
                    var at = player.position().add(forward.x * 10, 0.125, forward.z * 10);
                    var plane = StudioEntities.spawn(player.serverLevel(), ID, at, rotation,
                            StudioEntities.Options.DEFAULT.withSaved(true), null);
                    if (plane == null) return 0;
                    return Rideable.of(plane) instanceof SeatComponent seat && seat.board(plane, player) ? 1 : 0;
                })));
        NeoForge.EVENT_BUS.addListener(PlayerInteractEvent.EntityInteract.class, event -> {
            Entity plane = event.getTarget();
            if (!(Rideable.of(plane) instanceof SeatComponent seat) || event.getEntity().isShiftKeyDown()) return;
            if (!seat.board(plane, event.getEntity())) return;
            event.setCancellationResult(InteractionResult.sidedSuccess(plane.level().isClientSide()));
            event.setCanceled(true);
        });
    }

    @Override
    public String type() { return TYPE; }

    @Override
    public boolean replicatesByDefault() { return true; }

    @Override
    protected ModeTable buildModes(ModeTable table) {
        return table.put(new FlightMode()).starting(FlightMode.ID);
    }

    @Override
    protected PhysicsBodyTarget createPhysicsTarget(Entity entity) {
        return FlightPhysicsTarget.create(this, entity);
    }

    @Override
    public String physicsBodyName() { return RigidBodyComponent.BODY_NAME; }

    @Override
    protected void onPreSimulationTick(MoveInput input) {
        super.onPreSimulationTick(input);
        if (target() instanceof FlightPhysicsTarget physical && physical.isFor(hostEntity())) {
            env.blackboard.set(FlightMode.ID, physical);
        } else {
            env.blackboard.invalidate(FlightMode.ID);
        }
    }

    @Override
    protected boolean endedAlike(MoveEnd client, MoveEnd server) {
        return super.endedAlike(client, server) && Math.abs(MovementUtils.wrapDegrees(client.yaw() - server.yaw())) <= 4;
    }

    FlightState frame() { return state.block(FlightState.TYPE); }

    @ScriptCallable(pure = true)
    public float throttle() { return frame().throttle; }
    @ScriptCallable(pure = true)
    public boolean afterburner() { return throttle() > 1; }
    float deflection(int index) {
        return index == 3 ? frame().rudder : frame().panels.get(index);
    }
    @ScriptCallable(pure = true)
    public boolean gearUp() { return (frame().switches & 256) != 0; }
    @ScriptCallable(pure = true)
    public boolean canopyOpen() { return (frame().switches & 512) != 0; }
    @ScriptCallable(pure = true)
    public boolean braking() { return (frame().switches & 1024) != 0; }
    public boolean wheelsDownOnGround() { return (frame().switches & FlightIntent.WHEEL_CONTACT) != 0; }
    public boolean wheelBraking() { return (frame().switches & FlightIntent.WHEEL_BRAKE) != 0; }
    @ScriptCallable(pure = true)
    public int speed() { return rigid == null ? 0 : Math.round(rigid.getPhysicsLinearVelocity().length()); }
    int speedKmh() { return rigid == null ? 0 : Math.round(rigid.getPhysicsLinearVelocity().length() * 3.6f); }

    public void bindAircraft(RigidBodyComponent body, AerodynamicSurfaceComponent left,
                             AerodynamicSurfaceComponent right, AerodynamicSurfaceComponent foreLeft,
                             AerodynamicSurfaceComponent foreRight, AerodynamicSurfaceComponent fin) {
        bodyRef.set(body);
        leftRef.set(left);
        rightRef.set(right);
        foreLeftRef.set(foreLeft);
        foreRightRef.set(foreRight);
        finRef.set(fin);
        epoch = -1;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        resolveAircraft();
    }

    private void resolveAircraft() {
        var root = owner().root();
        epoch = root.structureEpoch();
        gearGroup = landingGear.resolve(root);
        rigid = bodyRef.resolve(root) instanceof RigidBodyComponent body ? body : null;
        airfoils = root.getComponentsInChildren(AerodynamicSurfaceComponent.class, new ArrayList<>());
        left = panel(leftRef);
        right = panel(rightRef);
        foreLeft = panel(foreLeftRef);
        foreRight = panel(foreRightRef);
        fin = panel(finRef);
    }

    private AerodynamicSurfaceComponent panel(ESComponentRef ref) {
        return ref.resolve(owner().root()) instanceof AerodynamicSurfaceComponent surface ? surface : null;
    }

    void releaseControls() {
        control.reset();
        var frame = frame();
        control.save(frame.history);
        frame.throttle = 0;
        frame.commandedThrottle = 0;
        frame.switches &= FlightIntent.SWITCHES;
        markStateDirty();
    }

    private transient boolean hadPassenger;

    private void applyPanels() {
        var panels = frame().panels;
        left.setDeflection(panels.x);
        right.setDeflection(panels.y);
        foreLeft.setDeflection(panels.z);
        foreRight.setDeflection(panels.z);
        fin.setDeflection(frame().rudder);
    }

    @Override
    public void updateTick(float seconds) {
        if (epoch != owner().root().structureEpoch()) resolveAircraft();
        Entity host = hostEntity();
        if (host == null) return;
        host.noPhysics = true;
        super.updateTick(seconds);
        if (gearGroup != null) gearGroup.setEnabled(!gearUp());
        if (!ready()) return;
        var shape = owner().getComponent(BodyShapeComponent.class);
        if (shape != null && shape.isActive() && host.getEyeHeight() != shape.standing().eyeHeight) host.refreshDimensions();
        if (host.level().isClientSide()) {
            applyPanels();
            if (hadPassenger && !host.isVehicle()) {
                var entry = owner().findByName("PilotEntry");
                var collider = entry == null ? null : entry.getComponent(ColliderComponent.class);
                if (collider != null && collider.isActive() && !collider.isPhysicsCollisionEnabled()) {
                    collider.leaveWorld();
                    collider.syncNow();
                }
            }
            hadPassenger = host.isVehicle();
        }
    }

    private boolean ready() {
        return rigid != null && left != null && right != null && foreLeft != null && foreRight != null && fin != null;
    }

    boolean prepare(FlightIntent intent, float seconds) {
        if (!ready()) return false;
        var body = rigid.currentBody();
        if (body == null || !body.isValid()) return false;
        var frame = frame();
        control.restore(frame.history);
        var seat = owner().getComponentInChildren(SeatComponent.class);
        boolean piloted = seat != null && seat.session != 0 && hostEntity().getControllingPassenger() != null;
        if (intent != null && (!piloted || intent.session != seat.session)) intent = null;
        if (piloted && intent != null) {
            frame.switches = intent.keys & FlightIntent.SWITCHES;
            frame.throttle = intent.throttle;
            frame.commandedThrottle = frame.throttle;
        } else if (!piloted) {
            frame.throttle = 0;
        }
        var heading = piloted && intent != null ? intent.heading : new Vector3f();
        int keys = piloted && intent != null ? intent.keys : 0;
        var panels = frame.panels;
        var rotation = body.rotation(new Quaternionf());
        var velocity = rotation.transformInverse(body.linearVelocity(new Vector3f()));
        var rates = rotation.transformInverse(body.angularVelocity(new Vector3f()));
        boolean ground = false;
        if (!gearUp()) {
            var origin = body.position(new Vector3d());
            ground = suspension(null, origin, rotation, 0, struts.z)
                    || suspension(null, origin, rotation, -struts.x, struts.y)
                    || suspension(null, origin, rotation, struts.x, struts.y);
        }
        frame.switches &= FlightIntent.SWITCHES;
        if (ground) {
            frame.switches |= FlightIntent.WHEEL_CONTACT;
            if (frame.throttle == 0) frame.switches |= keys & FlightIntent.WHEEL_BRAKE;
        }
        float speed = Math.max(0, -velocity.z);
        float authority = ground && speed < 0.5f ? 0 : Math.min(1, speed / 16);
        float limit = control.authority(rotation, velocity, seconds, Math.max(5, alphaLimit), Math.clamp(loadLimit, 2f, 20f), gravity);
        var mouse = heading.lengthSquared() > 0
                ? HeadingControl.steer(rotation.transformInverse(heading, new Vector3f()), this, ground)
                : HeadingControl.TargetRates.ZERO;
        var surfaces = new HeadingControl.Surfaces(0, 0, 0);
        if (piloted && authority > 0) {
            var target = mouse.command(keys, this, limit);
            if ((keys & 48) == 0 && autoLevelThreshold > 0 && heading.lengthSquared() > 0
                    && rotation.transform(new Vector3f(0, 0, -1)).angle(heading) <= Math.toRadians(autoLevelThreshold)) {
                float rate = HeadingControl.horizonRollRate(rotation, mouseRollRate) * limit;
                target = new HeadingControl.TargetRates(target.pitch(), target.yaw(), rate);
            }
            float pressure = 0.5f * AerodynamicSurfaceComponent.airDensity((body.position(new Vector3d()).y - level().getSeaLevel()) * foreLeft.altitudeScale) * speed * speed;
            surfaces = control.track(target, rates, seconds, this, pressure);
        } else {
            control.resetRates();
        }
        float trim = Math.clamp(36 * 36 / Math.max(1, speed * speed), 0.12f, 1f) * authority;
        float wingTrim = 1.5f * trim;
        float foreTrim = 4f * trim;
        float step = Math.clamp(slewRate, 1f, 360f) * seconds;
        panels.set(HeadingControl.slew(panels.x, wingTrim - surfaces.roll() * wingLimit, wingLimit + 7, step),
                HeadingControl.slew(panels.y, wingTrim + surfaces.roll() * wingLimit, wingLimit + 7, step),
                HeadingControl.slew(panels.z, foreTrim + surfaces.pitch() * canardLimit, Math.min(45, canardLimit + 12), step));
        frame.rudder = HeadingControl.slew(frame.rudder, -surfaces.yaw() * rudderLimit, rudderLimit, step);
        applyPanels();
        float gearStep = seconds / GEAR_TRAVEL_SECONDS;
        frame.extension += Math.clamp((gearUp() ? 0 : 1) - frame.extension, -gearStep, gearStep);
        control.save(frame.history);
        return true;
    }

    void applyForces(Body body, boolean firstStep) {
        var frame = frame();
        var panels = frame.panels;
        float throttle = frame.throttle;
        var rotation = body.rotation(new Quaternionf());
        var velocity = rotation.transformInverse(body.linearVelocity(new Vector3f()));
        var rates = rotation.transformInverse(body.angularVelocity(new Vector3f()));
        boolean ground = false;
        if (!gearUp()) {
            var origin = body.position(new Vector3d());
            ground = suspension(body, origin, rotation, 0, struts.z);
            ground |= suspension(body, origin, rotation, -struts.x, struts.y);
            ground |= suspension(body, origin, rotation, struts.x, struts.y);
        }
        float speed = Math.max(0, -velocity.z);
        float authority = ground && speed < 0.5f ? 0 : Math.min(1, speed / 16);
        float foreTrim = 4f * Math.clamp(36 * 36 / Math.max(1, speed * speed), 0.12f, 1f) * authority;
        float pitch = Math.clamp((panels.z - foreTrim) / Math.max(1, canardLimit), -1f, 1f);
        float bank = (panels.y - panels.x) / (2 * Math.max(1, wingLimit));
        float turn = -frame.rudder / Math.max(1, rudderLimit);
        float drag = 0.003f + 0.002f * frame.extension + (braking() ? 0.009f : 0);
        float thrust = thrustAcceleration * Math.min(1, throttle) + boostAcceleration * 10 * Math.max(0, throttle - 1);
        var acceleration = new Vector3f(-velocity.x * 1.8f, 0, -thrust - velocity.z * velocity.length() * drag);
        if (ground && wheelBraking()) acceleration.z -= Math.clamp(velocity.z * 8, -9f, 9f);
        acceleration.rotate(rotation).add(0, -gravity, 0).mul(body.mass());
        body.applyForceToCenter(acceleration.x, acceleration.y, acceleration.z);
        var torque = new Vector3f(pitch * 2.6f, turn * 2f, bank * 4).mul(authority).fma(-3.5f, rates);
        var inertia = body.massData(mass).inertia;
        torque.set(inertia.m00 * torque.x + inertia.m01 * torque.y + inertia.m02 * torque.z,
                inertia.m01 * torque.x + inertia.m11 * torque.y + inertia.m12 * torque.z,
                inertia.m02 * torque.x + inertia.m12 * torque.y + inertia.m22 * torque.z).rotate(rotation);
        body.applyTorque(torque.x, torque.y, torque.z);
        if (!firstStep) return;
        for (var surface : airfoils) {
            if (surface.isActive() && surface.isTickEnabled() && surface.resolveHolder() == rigid) surface.applySurface(rigid.owner(), body);
        }
    }

    private boolean suspension(Body body, Vector3d origin, Quaternionf rotation, float lateral, float aft) {
        var offset = rotation.transform(new Vector3f(lateral, strutHeight, aft));
        var up = rotation.transformUnitPositiveY(new Vector3f());
        var start = new Vec3(origin.x + offset.x, origin.y + offset.y, origin.z + offset.z);
        var end = start.add(-reach * up.x, -reach * up.y, -reach * up.z);
        var hit = level().clip(new ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, hostEntity()));
        if (hit.getType() != HitResult.Type.BLOCK) return false;
        if (body == null) return true;
        var point = new Vector3d(start.x, start.y, start.z);
        float compression = reach - (float) start.distanceTo(hit.getLocation());
        float vertical = body.pointVelocity(point.x, point.y, point.z, new Vector3f()).dot(up);
        float force = Math.clamp(compression * spring - vertical * damper, 0f, 22f) * body.mass();
        body.applyForce(up.x * force, up.y * force, up.z * force, point.x, point.y, point.z);
        return true;
    }
}
