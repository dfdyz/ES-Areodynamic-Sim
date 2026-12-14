package com.dfdyz.esareosim.es.editor.uitest;

import com.dfdyz.esareosim.ESAerodynamicsSim;
import com.dfdyz.esareosim.es.component.FlightComponent;
import com.dfdyz.esareosim.es.component.FlightInputComponent;
import com.dfdyz.esareosim.es.component.FlightCameraComponent;
import com.dfdyz.esareosim.es.component.FlightRig;
import com.lowdragmc.entitystudio.client.camera.ESCameraDriver;
import com.lowdragmc.entitystudio.client.runtime.MoverVisualOffset;
import net.minecraft.world.phys.Vec3;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.entitystudio.runtime.camera.CameraViewer;
import com.dfdyz.esareosim.es.component.HeadingControl;
import com.dfdyz.esareosim.es.component.AerodynamicSurfaceComponent;
import com.lowdragmc.entitystudio.client.input.ClientMouse;
import com.lowdragmc.entitystudio.client.input.ESInputRuntime;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.input.KeyCatalogue;
import com.lowdragmc.entitystudio.runtime.input.KeyKind;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import java.util.function.Consumer;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Vector3f;
import org.joml.Vector3d;
import com.lowdragmc.entitystudio.client.input.ClientKeys;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.AABB;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.*;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.*;
import java.util.ArrayList;
import java.util.HashSet;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import org.joml.Quaternionf;

@LDLRegisterClient(name = "es_aircraft", group = "es_areo_sim", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public final class FlightScenario implements UIScenario {
    private static final String[] BONES = {"舱盖", "活动瓣 01", "左上减速板", "前起落架"};

    private static boolean wheel(double notches) {
        return NeoForge.EVENT_BUS.post(new InputEvent.MouseScrollingEvent(0, notches, false, false, false, 0, 0)).isCanceled();
    }

    private static FlightInputComponent input() { return local().owner().getComponent(FlightInputComponent.class); }

    private static Quaternionf pose(AnimationComponent animation, String bone) {
        return animation.animationPose().getRotation(animation.poseSkeleton().indexOf(bone), new Quaternionf());
    }
    @Override
    public void configure(ScenarioOptions options) {
        options.requiresWorld(true).tags("es_areo_sim", "physics").settleAfterAssertions(false);
    }

    private static FlightComponent local() {
        var vehicle = Minecraft.getInstance().player.getVehicle();
        return vehicle == null ? null : ESEntityRuntime.find(vehicle, FlightComponent.class);
    }

    private static void motion(ServerContext context) {
        var vehicle = context.player().getVehicle();
        var flight = ESEntityRuntime.find(vehicle, FlightComponent.class);
        var rigid = flight.owner().getComponent(RigidBodyComponent.class);
        ESAerodynamicsSim.LOGGER.info("Aircraft {} throttle={} velocity={} rotation={} spin={}", vehicle.position(),
                flight.throttle(), rigid.getPhysicsLinearVelocity(), flight.owner().levelRotation(), rigid.getPhysicsAngularVelocityInDegrees());
    }

    @Override
    public void define(ScenarioBuilder scenario) {
        class CameraTrace implements Consumer<RenderFrameEvent.Post> {
            double lastTime, lastZ, maxJump, maxError, maxRoll;
            int cockpitFrames, chaseFrames;
            boolean detached;

            @Override
            public void accept(RenderFrameEvent.Post event) {
            var plane = local();
            if (plane == null || plane.throttle() < 0.9f) return;
            var camera = Minecraft.getInstance().gameRenderer.getMainCamera();
            var pose = ESCameraDriver.viewPointFor(camera);
            if (pose == null) return;
            var anchor = plane.owner().findByName(camera.isDetached() ? "Boom" : "Eyes").levelPosition(FrameTime.partialTicks());
            var pivot = pose.view().pivot;
            var shown = anchor.add(MoverVisualOffset.of(plane.hostEntity(), FrameTime.partialTicks()));
            maxError = Math.max(maxError, pivot.distance(shown.x, shown.y, shown.z));
            maxRoll = Math.max(maxRoll, Math.abs(pose.roll()));
            double now = FrameTime.worldSeconds();
            if (lastTime > 0 && detached == camera.isDetached() && now > lastTime) {
                maxJump = Math.max(maxJump, Math.abs(pivot.z - lastZ) - 75 * (now - lastTime));
            }
            lastZ = pivot.z;
            lastTime = now;
            detached = camera.isDetached();
            if (detached) chaseFrames++;
            else cockpitFrames++;
            }
        }
        var trace = new CameraTrace();
        scenario.teardown("release keys", context -> {
            NeoForge.EVENT_BUS.unregister(trace);
            ClientKeys.clearOverrides();
            context.mc().options.hideGui = true;
            Minecraft.getInstance().options.setCameraType(CameraType.FIRST_PERSON);
        }).teardownServer("remove aircraft", context -> {
            Integer id = context.get("plane");
            if (id != null && context.level().getEntity(id) != null) context.level().getEntity(id).discard();
        });
        scenario.setGameMode(GameType.CREATIVE).server("runway and aircraft command", context -> {
            var pilot = context.player();
            var start = pilot.blockPosition().above(24);
            for (int width = -7; width <= 7; width++) {
                for (int length = -5; length < 190; length++) {
                    context.level().setBlock(start.offset(width, -1, length), Blocks.STONE.defaultBlockState(), 2);
                }
            }
            pilot.connection.teleport(start.getX() + 0.5, start.getY(), start.getZ() + 0.5, 0, 8);
            context.put("height", start.getY());
            context.server().getCommands().performPrefixedCommand(pilot.createCommandSourceStack().withPermission(4), "j10c");
            context.check("command seats pilot", pilot.getVehicle() != null);
            if (pilot.getVehicle() != null) context.put("plane", pilot.getVehicle().getId());
        }).serverTicks(2).server("spawn pose", FlightScenario::motion).timeoutMs(12000).waitUntil("flight component replicated", context -> local() != null)
                .serverTicks(12).server("leave at authored exit", context -> {
                    var pilot = context.player();
                    var vehicle = pilot.getVehicle();
                    var root = ESEntityRuntime.find(vehicle, FlightComponent.class).owner();
                    context.check("no vanilla box", vehicle.getBbWidth() == 0 && vehicle.getBbHeight() == 0);
                    context.check("ten authored panels", root.findByName("AreoModel").getComponentsInChildren(AerodynamicSurfaceComponent.class, new ArrayList<>()).size() == 10);
                    var shapes = root.findByName("LandingGear").getComponentsInChildren(ColliderComponent.class, new ArrayList<>());
                    context.check("three wheels and struts live", shapes.size() == 6 && shapes.stream().allMatch(shape -> shape.isActive() && shape.isPhysicsCollisionEnabled()));
                    pilot.stopRiding();
                    context.check("exit near door", pilot.position().distanceTo(root.findByName("Exit").levelPosition()) < 1);
                }).serverTicks(6).step("right click ES cockpit collider", context -> {
                    var client = context.mc();
                    var player = client.player;
                    var plane = client.level.getEntity(context.<Integer>get("plane"));
                    var root = ESEntityRuntime.find(plane, FlightComponent.class).owner();
                    var eye = player.getEyePosition();
                    var target = root.findByName("Pilot").levelPosition().add(0, 0.7, 0);
                    var hit = ProjectileUtil.getEntityHitResult(player, eye, target, new AABB(eye, target).inflate(1),
                            entity -> entity.isPickable() && !entity.isSpectator(), player.entityInteractionRange() * player.entityInteractionRange());
                    context.check("ES volume picked in reach", hit != null && hit.getEntity() == plane && eye.distanceTo(hit.getLocation()) <= player.entityInteractionRange());
                    if (hit != null) client.gameMode.interact(player, hit.getEntity(), InteractionHand.MAIN_HAND);
                }).timeoutMs(5000).waitUntil("right click reseats pilot", context -> local() != null)
                .frames(8).screenshot("parked_cockpit").step("parked cockpit lens", context -> {
                    var camera = context.mc().gameRenderer.getMainCamera();
                    var eyes = local().owner().findByName("Eyes");
                    context.check("parked cockpit active", ESCameraDriver.placedCamera() == eyes.getComponent(FlightCameraComponent.class));
                    double error = camera.getPosition().distanceTo(eyes.levelPosition(FrameTime.partialTicks()).add(local().renderOffset()));
                    context.check("parked camera at eyes", error < 0.04, 0, error);
                }).step("chase camera", context -> {
                    context.mc().options.hideGui = false;
                    Minecraft.getInstance().options.setCameraType(CameraType.THIRD_PERSON_BACK);
                })
                .serverTicks(12).server("rest pose", FlightScenario::motion).screenshot("parked").step("inspect runtime import", context -> {
                    NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Post.class, trace);
                    var root = local().owner();
                    context.check("two ES cameras", root.getComponentsInChildren(CameraComponent.class, new ArrayList<>()).size() == 2);
                    var animation = root.getComponentInChildren(AnimationComponent.class);
                    context.check("ES rig bound", animation.hasRigLayers() && animation.poseSkeleton() != null);
                    for (String bone : BONES) context.put(bone, pose(animation, bone));
                    var names = new HashSet<String>();
                    var renderers = root.getComponentsInChildren(MeshRendererBase.class, new ArrayList<>());
                    context.check("airframe only", renderers.size() == 1);
                    for (var renderer : renderers) {
                        var mesh = renderer.mesh();
                        if (mesh == null) continue;
                        for (int part = 0; part < mesh.submeshCount(); part++) {
                            for (var target : mesh.submesh(part).morphTargets()) names.add(target.name());
                        }
                    }
                    context.check("36 shape keys", names.size() == 36, 36, names.size());
                    String ref = root.getComponent(InputContextComponent.class).contextRef();
                    context.put("context", ref);
                    context.check("ES context active", ESInputRuntime.get().isPushed(ref) && ESInputRuntime.get().consumesMouse());
                    context.check("native heading camera selected", ESCameraDriver.placedCamera() instanceof FlightCameraComponent);
                    var camera = root.findByName("Eyes").getComponent(FlightCameraComponent.class);
                    var viewer = new CameraViewer();
                    viewer.live = true;
                    viewer.detached = false;
                    viewer.lagSeconds = 0.05f;
                    float initialYaw = input().targetYaw();
                    float initialPitch = input().targetPitch();
                    camera.view(viewer, new CameraView());
                    input().setTargetAngles(initialYaw + 50, 100);
                    var angles = CameraView.lensAngles(camera.view(viewer, new CameraView()).rotation, new Vector3f());
                    context.check("damped follow without bank", angles.y > initialPitch && angles.y < 85 && Math.abs(angles.z) < 0.01f);
                    context.check("pitch clamps high", input().targetPitch() == 85);
                    input().setTargetAngles(initialYaw, -110);
                    context.check("pitch clamps low", input().targetPitch() == -85);
                    input().setTargetAngles(initialYaw, initialPitch);
                    context.put("forePose", pose(animation, "左鸭翼"));
                    context.check("wheel offered in ES editor", KeyCatalogue.candidates(KeyKind.AXIS).contains(FlightInputComponent.WHEEL));
                    context.check("wheel intercepted", wheel(24));
                    context.check("speed lock", HeadingControl.limit(80, 0, 1, 20, 6) == 0.25f);
                    context.check("AoA lock", HeadingControl.limit(35, 22, 1, 20, 6) == 0);
                    context.check("20G limit", local().loadLimit == 20 && HeadingControl.limit(35, 0, 12, 20, local().loadLimit) > 0
                            && HeadingControl.limit(35, 0, 20, 20, local().loadLimit) == 0);
                    context.check("slew both ways", HeadingControl.slew(-3, 12, 10, 2) == -1 && HeadingControl.slew(4, -10, 10, 2) == 2);
                    var outside = HeadingControl.steer(new Vector3f(0.6f, 0.3f, -0.7f), new Vector3f(), 7, 36, false);
                    var inside = HeadingControl.steer(new Vector3f(-0.1f, 0.5f, -0.8f), new Vector3f(), 7, 36, false);
                    context.check("roll before pull", outside.roll() < 0 && outside.pitch() == 0 && inside.pitch() > 0);
                    var lower = HeadingControl.steer(new Vector3f(0.5f, -0.4f, -0.8f), new Vector3f(), 10, 35, false);
                    context.check("lower sector outside pitch threshold", lower.roll() == 0 && lower.pitch() == 0 && lower.yaw() < 0);
                    context.check("full yaw during roll", outside.yaw() == -1 && inside.yaw() > 0);
                    context.check("pitch down inside threshold", HeadingControl.steer(new Vector3f(0.05f, -0.4f, -0.8f), new Vector3f(), 10, 35, false).pitch() < 0);
                    context.check("small lateral error cannot bypass pitch gate", HeadingControl.steer(new Vector3f(0.02f, 0.01f, -1), new Vector3f(), 10, 35, false).pitch() == 0);
                }).serverTicks(5).step("exit boost", context -> {
                    context.check("110 percent", local().afterburner() && local().throttle() == 1.1f, 1.1f, local().throttle());
                    wheel(-4);
                }).serverTicks(5).server("accelerate", context -> {
                    motion(context);
                    context.check("first decrease stops at 100 percent", ESEntityRuntime.find(context.player().getVehicle(), FlightComponent.class).throttle() == 1);
                }).serverTicks(22).server("takeoff roll", context -> {
                    motion(context);
                    var flight = ESEntityRuntime.find(context.player().getVehicle(), FlightComponent.class);
                    context.check("throttle via ES RPC", flight.throttle() > 0.95f);
                    context.check("forward motion", flight.owner().getComponent(RigidBodyComponent.class).getPhysicsLinearVelocity().z > 15);
                }).step("rotate", context -> {
                    ClientMouse.offer(0, -95);
                    ClientKeys.hold(KeySpec.vanilla("key.forward"), 1);
                })
                .timeoutMs(3000).waitUntil("canard moves between ticks", context -> {
                    var rig = local().owner().getComponent(FlightRig.class);
                    float start = rig.renderDeflection(2, 0);
                    float end = rig.renderDeflection(2, 1);
                    return end - start > 0.5f && Math.abs(rig.renderDeflection(2, 0.5f) - (start + end) / 2) < 0.001f;
                }).serverTicks(9).server("pitch", FlightScenario::motion).step("retract gear", context -> {
                    context.check("mouse axis moves target", input().targetPitch() < -10, "below -10", input().targetPitch());
                    context.check("W overrides pitch", local().owner().findByName("ForeLeft").getComponent(AerodynamicSurfaceComponent.class).getDeflection() > 0);
                    var root = local().owner();
                    var animation = root.getComponentInChildren(AnimationComponent.class);
                    Quaternionf rest = context.get("forePose");
                    float degrees = (float) Math.toDegrees(rest.difference(pose(animation, "左鸭翼")).angle());
                    float expected = root.getComponent(FlightRig.class).renderDeflection(2, FrameTime.partialTicks());
                    context.check("canard follows physical deflection", Math.abs(degrees - expected) < 1, expected, degrees);
                    ClientKeys.clearOverrides();
                    ClientKeys.hold(KeySpec.raw("key.keyboard.g"), 1);
                }).serverTicks(24).server("climb", context -> {
                    motion(context);
                    context.check("above runway", context.player().getVehicle().getY() > context.<Integer>get("height") + 4);
                    var flight = ESEntityRuntime.find(context.player().getVehicle(), FlightComponent.class);
                    context.check("gear removed from physics", flight.owner().findByName("LandingGear")
                            .getComponentsInChildren(ColliderComponent.class, new ArrayList<>()).stream().noneMatch(ColliderComponent::isActive));
                }).screenshot("climb").step("toggle canopy and brake", context -> {
                    var root = local().owner();
                    var rider = context.mc().player;
                    float time = FrameTime.partialTicks();
                    var feet = new Vec3(rider.xOld, rider.yOld, rider.zOld).lerp(rider.position(), time).add(MoverVisualOffset.of(rider, time));
                    var seat = root.findByName("Pilot");
                    var hips = seat.levelRotation(time).transform(new Vector3f(0, (float) rider.getVehicleAttachmentPoint(rider.getVehicle()).y, 0));
                    double drift = feet.add(hips.x, hips.y, hips.z).distanceTo(seat.levelPosition(time).add(local().renderOffset()));
                    context.check("rendered hips stay on seat", drift < 0.01, 0, drift);
                    var body = root.getComponent(RigidBodyComponent.class).currentBody();
                    var viewer = new CameraViewer().feet(1000, 2000, 3000).eyes(-1000, -2000, -3000);
                    viewer.live = true;
                    for (String name : new String[]{"Eyes", "Chase"}) {
                        var camera = root.findByName(name).getComponent(FlightCameraComponent.class);
                        viewer.detached = name.equals("Chase");
                        var offset = viewer.detached ? new Vector3f(0, 4.375344f, 0) : new Vector3f(0, 3.1053436f, -4.3f);
                        for (float partial : new float[]{0.1f, 0.5f, 0.9f}) {
                            viewer.partialTicks = partial;
                            var rotated = body.renderRotation(partial, new Quaternionf()).transform(new Vector3f(offset));
                            var expected = body.renderPosition(partial, new Vector3d()).add(rotated.x, rotated.y, rotated.z);
                            var correction = local().renderOffset();
                            expected.add(correction.x, correction.y, correction.z);
                            var actual = camera.view(viewer, new CameraView()).pivot;
                            context.check(name + " follows rendered aircraft at " + partial, actual.distance(expected) < 0.001, expected, actual);
                        }
                    }
                    context.check("camera restores viewer", viewer.feetX == 1000 && viewer.eyeZ == -3000);
                    context.check("gear latched", local().gearUp());
                    context.check("retracted gear inactive", !local().owner().findByName("LandingGear").isEnabled());
                    ClientKeys.clearOverrides();
                    ClientKeys.hold(KeySpec.raw("key.keyboard.c"), 1);
                    ClientKeys.hold(KeySpec.raw("key.keyboard.b"), 1);
                }).serverTicks(16).step("independent switches", context -> {
                    context.check("simultaneous controls", local().gearUp() && local().braking() && local().canopyOpen());
                    var animation = local().owner().getComponentInChildren(AnimationComponent.class);
                    for (String bone : BONES) {
                        Quaternionf initial = context.get(bone);
                        context.check(bone + " animated", Math.abs(initial.dot(pose(animation, bone))) < 0.99999f);
                    }
                    Minecraft.getInstance().options.setCameraType(CameraType.FIRST_PERSON);
                }).ticks(5).screenshot("pilot").step("bank left and turn", context -> {
                    ClientKeys.clearOverrides();
                    ClientKeys.hold(KeySpec.vanilla("key.left"), 1);
                    ClientKeys.hold(KeySpec.raw("key.keyboard.q"), 1);
                }).serverTicks(8).server("control response", context -> {
                    var vehicle = context.player().getVehicle();
                    var flight = ESEntityRuntime.find(vehicle, FlightComponent.class);
                    var body = flight.owner().getComponent(RigidBodyComponent.class).currentBody();
                    var rates = body.rotation(new Quaternionf()).transformInverse(body.angularVelocity(new org.joml.Vector3f()));
                    context.check("left roll", rates.z > 0.1f, "positive local roll", rates.z);
                    context.check("left yaw", rates.y > 0.02f, "positive local yaw", rates.y);
                }).step("banked chase", context -> {
                    context.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK);
                }).frames(4).step("opposite ES mappings", context -> {
                    var camera = context.mc().gameRenderer.getMainCamera();
                    float roll = CameraView.lensAngles(camera.rotation(), new Vector3f()).z;
                    context.check("banked chase stays level", Math.abs(roll) < 0.01, 0, roll);
                    context.check("both views sampled", trace.cockpitFrames > 2 && trace.chaseFrames > 2);
                    context.check("no frame jumps", trace.maxJump < 0.12, 0, trace.maxJump);
                    context.check("camera tracks rendered anchor", trace.maxError < 0.01, 0, trace.maxError);
                    context.check("no roll across frames", trace.maxRoll < 0.01, 0, trace.maxRoll);
                    ClientKeys.clearOverrides();
                    ClientKeys.hold(KeySpec.vanilla("key.back"), 1);
                    ClientKeys.hold(KeySpec.vanilla("key.right"), 1);
                    ClientKeys.hold(KeySpec.raw("key.keyboard.e"), 1);
                }).serverTicks(12).server("reverse inputs and exit", context -> {
                    motion(context);
                    var vehicle = context.player().getVehicle();
                    var flight = ESEntityRuntime.find(vehicle, FlightComponent.class);
                    var root = flight.owner();
                    context.check("S pitches down", root.findByName("ForeLeft").getComponent(AerodynamicSurfaceComponent.class).getDeflection() < 0);
                    context.check("D reverses roll", root.findByName("Left-BACK").getComponent(AerodynamicSurfaceComponent.class).getDeflection()
                            > root.findByName("Right-BACK").getComponent(AerodynamicSurfaceComponent.class).getDeflection());
                    context.check("E reverses rudder", root.findByName("Fin").getComponent(AerodynamicSurfaceComponent.class).getDeflection() > 0);
                    var body = root.getComponent(RigidBodyComponent.class).currentBody();
                    context.check("E turns right", body.rotation(new Quaternionf()).transformInverse(body.angularVelocity(new Vector3f())).y < 0);
                    context.player().stopRiding();
                    context.check("no stale driver", vehicle.getControllingPassenger() == null);
                    context.check("engine idle on exit", flight.throttle() == 0);
                }).ticks(5).step("release context", context -> {
                    context.check("vehicle input removed", !ESInputRuntime.get().isPushed(context.get("context")));
                    context.check("vanilla wheel restored", !wheel(1));
                });
    }
}
