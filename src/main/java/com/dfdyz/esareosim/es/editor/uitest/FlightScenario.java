package com.dfdyz.esareosim.es.editor.uitest;

import com.dfdyz.esareosim.ESAerodynamicsSim;
import com.dfdyz.esareosim.es.component.FlightComponent;
import com.dfdyz.esareosim.es.component.FlightInputComponent;
import com.dfdyz.esareosim.es.component.FlightKeys;
import com.lowdragmc.entitystudio.runtime.camera.CameraAnchor;
import com.dfdyz.esareosim.es.component.FlightRig;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter;
import com.dfdyz.esareosim.es.component.SeatComponent;
import com.lowdragmc.entitystudio.client.camera.ESCameraDriver;
import com.lowdragmc.entitystudio.client.runtime.MoverVisualOffset;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import net.neoforged.bus.api.EventPriority;
import org.joml.Matrix4f;
import net.minecraft.world.phys.Vec3;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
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
import com.lowdragmc.entitystudio.client.input.ClientKeys;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.AABB;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESStateSync;
import java.util.List;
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
    private static final String[] BONES = {"舱盖", "左上减速板", "前起落架"};
    private static final String NOZZLE = "活动瓣 01";

    private static boolean wheel(double notches) {
        return NeoForge.EVENT_BUS.post(new InputEvent.MouseScrollingEvent(0, notches, false, false, false, 0, 0)).isCanceled();
    }

    private static FlightInputComponent input() { return local().owner().getComponent(FlightInputComponent.class); }

    private static boolean exhaust(String name) {
        var player = local().owner().findByName(name).getComponent(com.lowdragmc.entitystudio.runtime.fx.FxPlayer.class);
        return player.isPlaying() && player.instance() != null;
    }

    private static float surfaceRipple(FlightComponent config, boolean boundary) {
        var controller = new HeadingControl();
        var measured = new Vector3f();
        float panel = 0;
        float ripple = 0;
        for (int tick = 0; tick < 40; tick++) {
            float noise = tick % 2 == 0 ? 0.0015f : -0.0015f;
            var direction = boundary ? new Vector3f(0.05f, -0.00882f + noise, -1) : new Vector3f(0, noise, -1);
            var target = HeadingControl.steer(direction.normalize(), config, false);
            var output = controller.track(target, measured, 0.05f, config);
            float travel = boundary ? config.wingLimit : config.canardLimit;
            float desired = (boundary ? output.roll() : output.pitch()) * travel;
            float next = HeadingControl.slew(panel, desired, travel, config.slewRate * 0.05f);
            if (tick >= 20) ripple = Math.max(ripple, Math.abs(next - panel));
            panel = next;
        }
        return ripple;
    }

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
            boolean samplingRoll;
            int cockpitFrames, chaseFrames, riderFrames;
            double maxDrift, maxTiltError, maxTilt;
            final Quaternionf lastRotation = new Quaternionf();
            final Quaternionf lastBodySample = new Quaternionf();
            double maxAngularJump, maxBodyJump;
            double maxBodyOffset, maxBodyAngle;
            final Matrix4f before = new Matrix4f();
            final Consumer<RenderPlayerEvent.Pre> capture = event -> {
                if (event.getEntity() == Minecraft.getInstance().player) before.set(event.getPoseStack().last().pose());
            };
            final Consumer<RenderPlayerEvent.Pre> measure = event -> {
                var rider = event.getEntity();
                if (rider != Minecraft.getInstance().player || local() == null || local().throttle() < 0.9f) return;
                float time = event.getPartialTick();
                var relative = before.invert().mul(event.getPoseStack().last().pose());
                var frame = IESEntity.of(rider).esGravityFrame(time, new Quaternionf());
                var delta = frame.transform(relative.getTranslation(new Vector3f()));
                var renderedUp = frame.transform(relative.transformDirection(new Vector3f(0, 1, 0))).normalize();
                var feet = new Vec3(rider.xOld, rider.yOld, rider.zOld).lerp(rider.position(), time)
                        .add(MoverVisualOffset.of(rider, time)).add(delta.x, delta.y, delta.z);
                var seat = local().owner().findByName("Pilot");
                var seatUp = seat.levelRotation(time).transformUnitPositiveY(new Vector3f());
                maxTilt = Math.max(maxTilt, Math.toDegrees(seatUp.angle(new Vector3f(0, 1, 0))));
                maxTiltError = Math.max(maxTiltError, Math.toDegrees(renderedUp.angle(seatUp)));
                var hips = frame.transform(relative.transformDirection(new Vector3f(0, (float) rider.getVehicleAttachmentPoint(rider.getVehicle()).y, 0)));
                var drawnSeat = seat.levelPosition(time).add(MoverVisualOffset.of(rider.getVehicle(), time));
                maxDrift = Math.max(maxDrift, feet.add(hips.x, hips.y, hips.z).distanceTo(drawnSeat));
                riderFrames++;
            };
            boolean detached;
            int exhaustFrames;
            double maxExhaustError;
            double maxUnlitError;
            final Vector3f effectPosition = new Vector3f();

            @Override
            public void accept(RenderFrameEvent.Post event) {
                var plane = local();
                if (plane == null || (!samplingRoll && plane.throttle() < 0.9f)) return;
                var camera = Minecraft.getInstance().gameRenderer.getMainCamera();
                var pose = ESCameraDriver.viewPointFor(camera);
                if (pose == null) return;
                if (camera.isDetached() && plane.afterburner() && plane.speed() > 30) {
                    float partial = FrameTime.partialTicks();
                    var offset = MoverVisualOffset.of(plane.hostEntity(), partial);
                    int lit = 0;
                    for (String name : List.of("burner", "afterburner")) {
                        var node = plane.owner().findByName(name);
                        var instance = node.getComponent(com.lowdragmc.entitystudio.client.fx.PhotonFxPlayerComponent.class).fxInstance();
                        if (instance == null || !instance.rootPosition(effectPosition)) {
                            maxExhaustError = Double.POSITIVE_INFINITY;
                            continue;
                        }
                        var anchorPosition = node.levelPosition(partial);
                        var rootPosition = new Vec3(effectPosition);
                        double error = anchorPosition.add(offset).distanceTo(rootPosition);
                        var emitter = (ParticleEmitter) instance.object(name.equals("burner") ? "glow0" : "plume" + FlightRig.PLUME_SEGMENTS);
                        if (emitter.getParticleAmount() == 0) {
                            maxUnlitError = Math.max(maxUnlitError, error);
                            continue;
                        }
                        lit++;
                        maxExhaustError = Math.max(maxExhaustError, error);
                    }
                    if (lit == 2) exhaustFrames++;
                }
                var anchor = plane.owner().findByName(camera.isDetached() ? "Boom" : "Eyes").levelPosition(FrameTime.partialTicks())
                        .add(MoverVisualOffset.of(plane.hostEntity(), FrameTime.partialTicks()));
                var pivot = pose.view().pivot;
                var shown = camera.isDetached() ? anchor.add(0, plane.hostEntity().getEyeHeight(), 0) : anchor;
                maxError = Math.max(maxError, pivot.distance(shown.x, shown.y, shown.z));
                var lens = pose.view().position;
                var actual = camera.getPosition();
                maxError = Math.max(maxError, lens.distance(actual.x, actual.y, actual.z));
                maxRoll = Math.max(maxRoll, Math.abs(pose.roll()));
                double now = (plane.hostEntity().tickCount + (double) FrameTime.partialTicks()) / 20;
                var rotation = plane.owner().levelRotation(FrameTime.partialTicks());
                var body = plane.owner().getComponent(RigidBodyComponent.class).currentBody();
                if (body == null || !body.isValid()) return;
                var sample = body.renderRotation(FrameTime.partialTicks(), new Quaternionf());
                var position = plane.owner().levelPosition(FrameTime.partialTicks());
                var physical = plane.hostEntity().getPosition(FrameTime.partialTicks());
                maxBodyOffset = Math.max(maxBodyOffset, physical.distanceTo(position));
                var expected = plane.renderOrientation(FrameTime.partialTicks(), new Quaternionf()).rotateY((float) Math.PI);
                var difference = expected.difference(rotation, new Quaternionf());
                maxBodyAngle = Math.max(maxBodyAngle, Math.toDegrees(2 * Math.atan2(
                        Math.sqrt(difference.x * difference.x + difference.y * difference.y + difference.z * difference.z), Math.abs(difference.w))));
                if (lastTime > 0 && detached == camera.isDetached() && now > lastTime) {
                    double bodyAngle = 2 * Math.acos(Math.min(1, Math.abs(lastBodySample.dot(sample))));
                    maxBodyJump = Math.max(maxBodyJump, Math.toDegrees(bodyAngle - 2 * (now - lastTime)));
                    double angle = 2 * Math.acos(Math.min(1, Math.abs(lastRotation.dot(rotation))));
                    maxAngularJump = Math.max(maxAngularJump, Math.toDegrees(angle - 2 * (now - lastTime)));
                    maxJump = Math.max(maxJump, Math.abs(pivot.z - lastZ) - 75 * (now - lastTime));
                }
                lastRotation.set(rotation);
                lastBodySample.set(sample);
                lastZ = pivot.z;
                lastTime = now;
                detached = camera.isDetached();
                if (detached) chaseFrames++;
                else cockpitFrames++;
            }
        }
        var trace = new CameraTrace();
        class Cruise implements Consumer<net.neoforged.neoforge.event.tick.ServerTickEvent.Post> {
            FlightComponent aircraft;
            int samples;
            final Vector3f previous = new Vector3f();
            final Vector3f change = new Vector3f();
            float peak;
            boolean cycling;
            float transitionPeak;
            float speedStep;
            float previousSpeed;
            float previousStep;
            int rollTick = -1;
            float ripple;
            float releasePeak;
            int rollDirection;

            public void accept(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event) {
                if (aircraft == null || (!cycling && !aircraft.gearUp())) return;
                var body = aircraft.owner().getComponent(RigidBodyComponent.class).currentBody();
                var rates = body.rotation(new Quaternionf()).transformInverse(body.angularVelocity(new Vector3f()));
                var delta = rates.sub(previous, new Vector3f());
                float speed = body.linearVelocity(new Vector3f()).length();
                if (rollTick >= 0) {
                    rollTick++;
                    if (rollDirection == 0 && rollTick >= 18) releasePeak = Math.max(releasePeak, Math.abs(rates.z));
                    if (rollDirection != 0 && rollTick >= 18) ripple = Math.max(ripple, Math.abs(delta.z));
                }
                float step = speed - previousSpeed;
                if (cycling) {
                    speedStep = Math.max(speedStep, Math.abs(step - previousStep));
                    transitionPeak = Math.max(transitionPeak, delta.distance(change));
                } else if (++samples > 20) peak = Math.max(peak, delta.distance(change));
                previous.set(rates);
                previousSpeed = speed;
                previousStep = step;
                change.set(delta);
            }
        }
        var cruise = new Cruise();
        scenario.teardown("release keys", context -> {
            context.mc().getEntityRenderDispatcher().setRenderHitBoxes(false);
            NeoForge.EVENT_BUS.unregister(trace);
            NeoForge.EVENT_BUS.unregister(trace.capture);
            NeoForge.EVENT_BUS.unregister(trace.measure);
            ClientKeys.clearOverrides();
            context.mc().options.hideGui = true;
            Minecraft.getInstance().options.setCameraType(CameraType.FIRST_PERSON);
        }).teardownServer("remove aircraft", context -> {
            NeoForge.EVENT_BUS.unregister(cruise);
            Integer id = context.get("plane");
            if (id != null && context.level().getEntity(id) != null) context.level().getEntity(id).discard();
        });
        scenario.setGameMode(GameType.CREATIVE).step("start in first person", context -> {
            var lens = new Quaternionf().rotationYXZ(1.2f, -0.6f, 0);
            var bank = new Quaternionf(lens).rotateZ(1.2f);
            var nose = bank.transform(new Vector3f(0, 0, -1));
            var aim = lens.transform(new Vector3f(0, 0, -1));
            context.check("pitched lens concentric headings", FlightKeys.projectDirection(nose, lens, 85, 853, 481)
                    .distance(FlightKeys.projectDirection(aim, lens, 85, 853, 481)) < 0.001f);
            context.check("bank correction follows horizon", HeadingControl.horizonRollRate(bank, 2) < 0
                    && HeadingControl.horizonRollRate(bank.rotateZ(-2.4f), 2) > 0 && Math.abs(HeadingControl.horizonRollRate(lens, 2)) < 0.0001f);
            context.mc().options.setCameraType(CameraType.FIRST_PERSON);
        }).server("runway and aircraft command", context -> {
            var pilot = context.player();
            var start = pilot.blockPosition().above(24);
            for (int width = -7; width <= 7; width++) {
                for (int length = -5; length < 900; length++) {
                    context.level().setBlock(start.offset(width, -1, length), Blocks.STONE.defaultBlockState(), 2);
                }
            }
            pilot.connection.teleport(start.getX() + 0.5, start.getY(), start.getZ() + 0.5, 0, 8);
            context.put("height", start.getY());
            context.server().getCommands().performPrefixedCommand(pilot.createCommandSourceStack().withPermission(4), "j10c");
            context.check("command seats pilot", pilot.getVehicle() != null);
            if (pilot.getVehicle() != null) context.put("plane", pilot.getVehicle().getId());
        }).serverTicks(2).server("spawn pose", FlightScenario::motion).timeoutMs(12000).waitUntil("flight component replicated", context -> local() != null)
                .serverTicks(12).step("automatic chase camera", context -> {
                    context.check("pilot predicts physics", local().role() == com.lowdragmc.entitystudio.runtime.movement.MovementRole.AUTONOMOUS
                            && local().movesInThePhysics(), "autonomous physics", local().role() + " " + local().target());
                    context.check("command selects rear view", context.mc().options.getCameraType() == CameraType.THIRD_PERSON_BACK);
                    var arm = local().owner().findByName("Chase").getComponent(CameraComponent.class).arm();
                    context.put("boomPosition", new Vector3f(arm.owner().transform().localPosition()));
                    context.put("armLength", arm.targetArmLength);
                    context.put("armLag", arm.rotationLagSpeed);
                    arm.owner().transform().localPosition(0, 2.35f - local().hostEntity().getEyeHeight(), -4.3f);
                    arm.targetArmLength = 3;
                    arm.rotationLagSpeed = 0;
                    ClientKeys.hold(KeySpec.raw("key.keyboard.c"), 1);
                    ClientMouse.offer(90 / input().mouseSensitivity, 0);
                }).serverTicks(5).screenshot("pilot_side").step("restore chase arm", context -> {
                    ClientKeys.clearOverrides();
                    var arm = local().owner().findByName("Chase").getComponent(CameraComponent.class).arm();
                    Vector3f position = context.get("boomPosition");
                    arm.owner().transform().localPosition(position.x, position.y, position.z);
                    arm.targetArmLength = context.get("armLength");
                    arm.rotationLagSpeed = context.get("armLag");
                }).step("departure for distant landing", context -> {
                    context.put("taxiStart", local().hostEntity().position());
                    wheel(20);
                }).serverTicks(38).step("short climb", context -> input().setTargetAngles(0, -6))
                .serverTicks(45).server("airborne", FlightScenario::motion).step("level off", context -> input().setTargetAngles(0, -2))
                .timeoutMs(16000).waitUntil("approach", context -> local().hostEntity().position().z - context.<Vec3>get("taxiStart").z > 405)
                .server("approach height", FlightScenario::motion).step("descend", context -> {
                    wheel(-20);
                    input().setTargetAngles(0, 2);
                }).timeoutMs(14000).waitUntil("land", context -> local().wheelsDownOnGround())
                .server("touchdown", FlightScenario::motion)
                .step("stop on distant runway", context -> wheel(-20))
                .timeoutMs(12000).serverTicks(130).server("leave at authored exit", context -> {
                    var pilot = context.player();
                    var vehicle = pilot.getVehicle();
                    var root = ESEntityRuntime.find(vehicle, FlightComponent.class).owner();
                    context.check("parked over 500m from spawn", vehicle.position().distanceTo(context.<Vec3>get("taxiStart")) > 500 && vehicle.getDeltaMovement().length() < 0.05, "parked", vehicle.position() + " " + vehicle.getDeltaMovement());
                    context.check("no vanilla box", vehicle.getBbWidth() == 0 && vehicle.getBbHeight() == 0);
                    var model = root.findByName("AreoModel");
                    context.check("nine authored panels including body fin", model.getComponentsInChildren(AerodynamicSurfaceComponent.class, new ArrayList<>()).size() == 9
                            && model.findByName("Body").findByName("Fin2").getComponent(AerodynamicSurfaceComponent.class) != null);
                    var shapes = root.findByName("LandingGear").getComponentsInChildren(ColliderComponent.class, new ArrayList<>());
                    context.check("three wheels and struts live", shapes.size() == 6 && shapes.stream().allMatch(shape -> shape.isActive() && shape.isPhysicsCollisionEnabled()));
                    for (String name : new String[]{"Nose", "MainLeft", "MainRight"}) {
                        var colliders = root.findByName("LandingGear").findByName(name).getComponentsInChildren(ColliderComponent.class, new ArrayList<>());
                        float radius = name.equals("Nose") ? 0.2f : 0.31f;
                        context.check(name + " spherical wheel and box strut", colliders.stream().anyMatch(part ->
                                part.shape().kind == EsShape.Kind.SPHERE && part.shape().radius == radius && part.offset().lengthSquared() == 0)
                                && colliders.stream().anyMatch(part -> part.shape().kind == EsShape.Kind.BOX));
                    }
                    var seat = root.findByName("Pilot").getComponent(SeatComponent.class);
                    var hips = root.levelRotation().transformInverse(pilot.position().subtract(root.levelPosition()).toVector3f())
                            .add(0, (float) pilot.getVehicleAttachmentPoint(vehicle).y, 0);
                    context.check("pilot sits in front of cockpit backrest", hips.distance(0, 2.0453436f, -4.48f) < 0.04f, "cockpit seat", hips);
                    context.check("driver owns seat", seat.occupantId() == pilot.getId() && vehicle.getControllingPassenger() == pilot);
                    context.check("occupied seat rejects boarding", !seat.canAddPassenger(vehicle, pilot));
                    pilot.stopRiding();
                    context.check("seat released", seat.occupantId() == -1 && vehicle.getControllingPassenger() == null);
                    context.check("exit near door", pilot.position().distanceTo(root.findByName("Exit").levelPosition()) < 1);
                }).serverTicks(6).server("server checks parked cockpit", context -> {
                    var plane = context.level().getEntity(context.<Integer>get("plane"));
                    var root = ESEntityRuntime.find(plane, FlightComponent.class).owner();
                    var target = root.findByName("Pilot").levelPosition().add(0, 0.7, 0);
                    var eye = context.player().getEyePosition();
                    var hit = ProjectileUtil.getEntityHitResult(context.player(), eye, target, new AABB(eye, target).inflate(1), entity -> entity == plane, 36);
                    context.check("server can target parked cockpit", hit != null, target, hit);
                }).step("right click ES cockpit collider", context -> {
                    var client = context.mc();
                    context.check("first person restored on exit", client.options.getCameraType() == CameraType.FIRST_PERSON);
                    client.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                    var player = client.player;
                    var plane = client.level.getEntity(context.<Integer>get("plane"));
                    var root = ESEntityRuntime.find(plane, FlightComponent.class).owner();
                    var eye = player.getEyePosition();
                    var target = root.findByName("Pilot").levelPosition().add(0, 0.7, 0);
                    var entry = root.findByName("PilotEntry").getComponent(ColliderComponent.class);
                    context.check("distant entry follows pilot", target.distanceTo(entry.worldPositionAbsolute()) < 0.25, target, entry.worldPositionAbsolute());
                    for (int station = -3; station <= 3; station++) {
                        var center = target.add(new Vec3(root.levelRotation().transform(new Vector3f(0, 0, station))));
                        var offset = new Vec3(root.levelRotation().transform(new Vector3f(3, 0, 0)));
                        var from = center.add(offset);
                        var to = center.subtract(offset);
                        var cross = ProjectileUtil.getEntityHitResult(player, from, to, new AABB(from, to).inflate(1), entity -> entity == plane, 36);
                        context.check("cockpit ray at station " + station, (cross != null) == (Math.abs(station) <= 1));
                    }
                    var hit = ProjectileUtil.getEntityHitResult(player, eye, target, new AABB(eye, target).inflate(1),
                            entity -> entity.isPickable() && !entity.isSpectator(), player.entityInteractionRange() * player.entityInteractionRange());
                    context.check("ES volume picked in reach", hit != null && hit.getEntity() == plane && eye.distanceTo(hit.getLocation()) <= player.entityInteractionRange());
                    if (hit != null) client.gameMode.interact(player, hit.getEntity(), InteractionHand.MAIN_HAND);
                }).timeoutMs(5000).waitUntil("right click reseats pilot", context -> local() != null)
                .ticks(3).step("manual cockpit override", context -> {
                    context.check("boarding selects rear view", context.mc().options.getCameraType() == CameraType.THIRD_PERSON_BACK);
                    context.mc().options.setCameraType(CameraType.FIRST_PERSON);
                })
                .frames(8).screenshot("parked_cockpit").step("parked cockpit lens", context -> {
                    var camera = context.mc().gameRenderer.getMainCamera();
                    var eyes = local().owner().findByName("Eyes");
                    context.check("parked cockpit active", ESCameraDriver.placedCamera() == eyes.getComponent(CameraComponent.class));
                    double error = camera.getPosition().distanceTo(eyes.levelPosition(FrameTime.partialTicks()));
                    context.check("parked camera at eyes", error < 0.04, 0, error);
                    var root = local().owner();
                    float partial = FrameTime.partialTicks();
                    var lens = root.levelRotation(partial).transformInverse(camera.getPosition().subtract(root.levelPosition(partial)).toVector3f());
                    context.check("cockpit lens retains authored airframe position", lens.distance(0, 3.1053436f, -4.3f) < 0.04f, "original lens", lens);
                    context.put("parkedForward", local().owner().levelRotation().transform(new Vector3f(0, 0, -1)));
                    context.put("parkedYaw", input().targetYaw());
                    ClientMouse.offer(240, 0);
                }).serverTicks(14).step("turn view while parked", context -> {
                    Vector3f before = context.get("parkedForward");
                    Vector3f after = local().owner().levelRotation().transform(new Vector3f(0, 0, -1));
                    var view = context.mc().gameRenderer.getMainCamera().rotation().transform(new Vector3f(0, 0, -1));
                    context.check("parked view turns", before.angle(view) > 0.3f);
                    double drift = Math.toDegrees(before.angle(after));
                    context.check("parked aircraft holds heading", drift < 0.2, 0, drift);
                    input().setTargetAngles(context.<Float>get("parkedYaw"), input().targetPitch());
                }).frames(3).step("free look", context -> {
                    context.put("aimBeforeLook", input().target());
                    context.put("canopyBeforeLook", local().canopyOpen());
                    ClientKeys.hold(KeySpec.raw("key.keyboard.c"), 1);
                    ClientMouse.offer(-220, 60);
                }).serverTicks(5).step("independent view", context -> {
                    Vector3f aim = context.get("aimBeforeLook");
                    var view = context.mc().gameRenderer.getMainCamera().rotation().transform(new Vector3f(0, 0, -1));
                    context.check("look around preserves heading", aim.distance(input().target()) < 0.0001f && aim.angle(view) > 0.3f);
                    context.check("C leaves canopy alone", local().canopyOpen() == context.<Boolean>get("canopyBeforeLook"));
                    ClientKeys.clearOverrides();
                }).frames(4).step("chase camera", context -> {
                    var view = context.mc().gameRenderer.getMainCamera().rotation().transform(new Vector3f(0, 0, -1));
                    Vector3f aim = context.get("aimBeforeLook");
                    context.check("release restores view", view.angle(aim) < 0.002f && aim.distance(input().target()) < 0.0001f);
                    context.mc().options.hideGui = false;
                    Minecraft.getInstance().options.setCameraType(CameraType.THIRD_PERSON_BACK);
                }).serverTicks(5).step("idle is not braking", context -> {
                    context.check("wheels grounded at zero throttle", local().wheelsDownOnGround() && !local().wheelBraking() && local().throttle() == 0);
                    wheel(-1);
                }).serverTicks(5).screenshot("wheel_brake").server("wheel brake without airbrake", context -> {
                    var flight = ESEntityRuntime.find(context.player().getVehicle(), FlightComponent.class);
                    context.check("ground brake only", flight.wheelBraking() && !flight.braking() && flight.throttle() == 0);
                }).step("release wheel brake", context -> {
                    context.check("predicted wheel brake", local().wheelBraking());
                    wheel(1);
                }).serverTicks(5).server("rest pose", FlightScenario::motion).screenshot("parked").step("inspect runtime import", context -> {
                    context.check("wheel brake releases at idle", !local().wheelBraking() && local().throttle() == 0);
                    NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, false, RenderPlayerEvent.Pre.class, trace.capture);
                    NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, RenderPlayerEvent.Pre.class, trace.measure);
                    var root = local().owner();
                    context.check("two ES cameras", root.getComponentsInChildren(CameraComponent.class, new ArrayList<>()).size() == 2);
                    var animation = root.getComponentInChildren(AnimationComponent.class);
                    context.check("ES rig bound", animation.hasRigLayers() && animation.poseSkeleton() != null);
                    for (String bone : BONES) context.put(bone, pose(animation, bone));
                    var names = new HashSet<String>();
                    var renderers = root.getComponentsInChildren(MeshRendererBase.class, new ArrayList<>());
                    context.check("airframe only", renderers.size() == 1);
                    for (var renderer : renderers) {
                        var slots = renderer.materials();
                        context.check("three editable aircraft materials", slots.length == 3);
                        for (int slot = 0; slot < slots.length; slot++) {
                            var material = root.tree().assets().get(com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds.MATERIAL, slots[slot]);
                            context.check("ES LabPBR slot " + slot, slots[slot].equals(AircraftMaterials.reference(slot))
                                    && material instanceof com.lowdragmc.entitystudio.core.material.MaterialData data
                                    && data.shaderRef().equals("es:lit") && !data.baseColor().isEmpty()
                                    && data.texture("Normal").ref().endsWith("_n.png)") && data.texture("Specular").ref().endsWith("_s.png)"),
                                    "editable material with normal and specular", slots[slot]);
                        }
                        var mesh = renderer.mesh();
                        if (mesh == null) continue;
                        var bounds = mesh.bounds();
                        float length = (bounds[5] - bounds[2]) * renderer.owner().transform().localToWorld().getScale(new Vector3f()).z;
                        context.check("airframe length in metres", Math.abs(length - 16.9f) < 0.001f, 16.9f, length);
                        for (int part = 0; part < mesh.submeshCount(); part++) {
                            for (var target : mesh.submesh(part).morphTargets()) names.add(target.name());
                        }
                    }
                    context.check("36 shape keys", names.size() == 36, 36, names.size());
                    String ref = root.getComponent(InputContextComponent.class).contextRef();
                    context.put("context", ref);
                    context.check("ES context active", ESInputRuntime.get().isPushed(ref) && ESInputRuntime.get().consumesMouse());
                    var chase = root.findByName("Chase").getComponent(CameraComponent.class);
                    context.check("native chase camera selected", ESCameraDriver.placedCamera() == chase && chase.getClass() == CameraComponent.class);
                    var camera = root.findByName("Eyes").getComponent(CameraComponent.class);
                    context.check("native seat camera", camera.getClass() == CameraComponent.class && camera.anchor == CameraAnchor.OBJECT
                            && camera.owner().parent() == root.findByName("Pilot"));
                    context.check("vehicle eye height", Math.abs(local().hostEntity().getEyeHeight() - 2.1f) < 0.001, 2.1f, local().hostEntity().getEyeHeight());
                    float initialYaw = input().targetYaw();
                    float initialPitch = input().targetPitch();
                    input().setTargetAngles(initialYaw + 50, 100);
                    context.check("damped driver view", chase.arm().rotationLagSpeed == 2 && chase.arm().followViewRotation);
                    context.check("client seat reassigned", root.findByName("Pilot").getComponent(SeatComponent.class).occupantId() == context.mc().player.getId());
                    context.check("pitch clamps high", input().targetPitch() == 85);
                    input().setTargetAngles(initialYaw, -110);
                    context.check("pitch clamps low", input().targetPitch() == -85);
                    input().setTargetAngles(initialYaw, initialPitch);
                    context.put("forePose", pose(animation, "左鸭翼"));
                    context.put("closedNozzle", pose(animation, NOZZLE));
                    context.put("rudderRest", pose(animation, "方向舵"));
                    context.put("initialRudder", root.getComponent(FlightRig.class).appliedRudder());
                    context.check("wheel offered in ES editor", KeyCatalogue.candidates(KeyKind.AXIS).contains(FlightInputComponent.WHEEL));
                    context.check("idle nozzle dark", !exhaust("burner") && !exhaust("afterburner"));
                    context.check("wheel intercepted", wheel(16));
                    context.check("AoA lock", HeadingControl.limit(22, 1, 20, 6) == 0);
                    context.check("20G limit", local().loadLimit == 20 && HeadingControl.limit(0, 12, 20, local().loadLimit) > 0
                            && HeadingControl.limit(0, 20, 20, local().loadLimit) == 0);
                    context.check("slew both ways", HeadingControl.slew(-3, 12, 10, 2) == -1 && HeadingControl.slew(4, -10, 10, 2) == 2);
                    var outside = HeadingControl.steer(new Vector3f(0.6f, 0.3f, -0.7f), local(), false);
                    var inside = HeadingControl.steer(new Vector3f(-0.1f, 0.5f, -0.8f), local(), false);
                    context.check("roll before pull", outside.roll() < 0 && outside.pitch() == 0 && inside.pitch() > 0);
                    var lower = HeadingControl.steer(new Vector3f(0.5f, -0.4f, -0.8f), local(), false);
                    context.check("lower sector outside pitch threshold", lower.roll() == 0 && lower.pitch() == 0 && lower.yaw() < 0);
                    context.check("full yaw during roll", outside.yaw() == -local().mouseYawRate && inside.yaw() > 0);
                    context.check("pitch down inside threshold", HeadingControl.steer(new Vector3f(0.05f, -0.4f, -0.8f), local(), false).pitch() < 0);
                    for (float sign : new float[]{-1, 1}) {
                        var diagonal = HeadingControl.steer(new Vector3f(0.02f, sign * 0.01f, -1), local(), false);
                        var vertical = HeadingControl.steer(new Vector3f(0, sign * 0.01f, -1), local(), false);
                        context.check("fine diagonal preserves pitch " + sign, diagonal.pitch() == vertical.pitch()
                                && diagonal.yaw() < 0 && diagonal.roll() == 0, vertical.pitch(), diagonal);
                    }
                    float margin = HeadingControl.limit(19, 1, 20, 6);
                    var limited = inside.command(0, local(), margin);
                    var manual = inside.command(8, local(), margin);
                    context.check("AoA limits mouse and keyboard together", limited.pitch() > 0 && limited.pitch() < inside.pitch()
                            && manual.pitch() == -local().keyboardPitchRate * margin && manual.yaw() == limited.yaw() && manual.roll() == limited.roll());
                    var maximum = inside.command(4 | 16 | 64, local(), 1);
                    var envelope = new HeadingControl();
                    float slow = envelope.authority(new Quaternionf(), new Vector3f(0, 0, -35), 0.05f, 20, 6, 9.81f);
                    float fast = envelope.authority(new Quaternionf(), new Vector3f(0, 0, -160), 0.05f, 20, 6, 9.81f);
                    context.check("airspeed preserves mouse and key rates", slow == 1 && fast == slow
                            && inside.command(0, local(), fast).equals(inside) && inside.command(4 | 16 | 64, local(), fast).equals(maximum));
                    context.check("load limits all overridden axes", inside.command(4 | 16 | 64, local(), HeadingControl.limit(0, 20, 20, 20)).equals(HeadingControl.TargetRates.ZERO));
                    var measured = new Vector3f(manual.pitch(), manual.yaw(), manual.roll());
                    var pid = new HeadingControl();
                    float centerRipple = surfaceRipple(local(), false);
                    float boundaryRipple = surfaceRipple(local(), true);
                    ESAerodynamicsSim.LOGGER.info("Aircraft peak step in degrees: canard={} wing={}", centerRipple, boundaryRipple);
                    var fine = HeadingControl.steer(new Vector3f(0, 0.0015f, -1).normalize(), local(), false);
                    context.check("fine aim retains linear pitch response and full keyboard override",
                            Math.abs(fine.pitch() - Math.atan(0.0015) * local().mousePitchGain * local().mousePitchRate) < 0.000001
                            && fine.command(8, local(), 1).pitch() == -local().keyboardPitchRate);
                    context.check("steady canard near aim", centerRipple < 0.05f, 0, centerRipple);
                    context.check("steady wing across roll boundary", boundaryRipple < 0.1f, 0, boundaryRipple);
                    context.check("matched rates neutralize fresh control", pid.track(manual, measured, 0.05f, local()).equals(new HeadingControl.Surfaces(0, 0, 0)));
                    var correction = pid.track(manual, measured.mul(1.5f), 0.05f, local());
                    context.check("overspeed reverses controls", correction.pitch() > 0 && correction.yaw() < 0 && correction.roll() < 0);
                    pid.reset();
                    var small = new HeadingControl.TargetRates(0.1f, 0, 0);
                    var stopped = new Vector3f();
                    for (int tick = 0; tick < 15; tick++) pid.track(small, stopped, 0.05f, local());
                    var first = pid.track(small, stopped, 0.05f, local());
                    var next = pid.track(small, stopped, 0.05f, local());
                    context.check("persistent pitch error integrates independently", next.pitch() > first.pitch() && next.yaw() == 0 && next.roll() == 0);
                    context.check("sustained fine input retains proportional gain", first.pitch() >= local().pitchKp * small.pitch());
                    pid.reset();
                    pid.track(HeadingControl.TargetRates.ZERO, stopped, 0.05f, local());
                    context.check("measured acceleration adds damping", pid.track(small, new Vector3f(0.1f, 0, 0), 0.05f, local()).pitch() < 0);
                    pid.reset();
                    for (int tick = 0; tick < 100; tick++) pid.track(maximum, stopped, 0.05f, local());
                    for (int tick = 0; tick < 24; tick++) pid.track(HeadingControl.TargetRates.ZERO, stopped, 0.05f, local());
                    var residual = pid.track(HeadingControl.TargetRates.ZERO, stopped, 0.05f, local());
                    context.check("saturation prevents windup", Math.abs(residual.pitch()) + Math.abs(residual.yaw()) + Math.abs(residual.roll()) < 0.001f);
                }).serverTicks(5).screenshot("internal_glow").step("internal glow", context -> {
                    context.check("80 percent internal glow only", local().throttle() == 0.8f && exhaust("burner") && !exhaust("afterburner"));
                    var glow = local().owner().findByName("burner").getComponent(com.lowdragmc.entitystudio.client.fx.PhotonFxPlayerComponent.class).fxInstance();
                    var wall = (com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter) glow.object("glow0");
                    context.check("wall recessed inside nozzle", Math.abs(wall.transform().localPosition().z + 0.12f) < 0.001f);
                    context.check("wall warming up", wall.getRGBAColor().w > 0 && wall.getRGBAColor().w < 0.16f, "0..0.16", wall.getRGBAColor().w);
                    var arm = local().owner().findByName("Chase").getComponent(CameraComponent.class).arm();
                    arm.owner().transform().localPosition(0, 2.2f - local().hostEntity().getEyeHeight(), 8.4f);
                    arm.targetArmLength = 4;
                    arm.rotationLagSpeed = 0;
                    ClientKeys.hold(KeySpec.raw("key.keyboard.c"), 1);
                    ClientMouse.offer(65 / input().mouseSensitivity, 8 / input().mouseSensitivity);
                    wheel(5);
                }).serverTicks(5).screenshot("half_boost").step("measure partial boost", context -> {
                    var instance = local().owner().findByName("afterburner").getComponent(com.lowdragmc.entitystudio.client.fx.PhotonFxPlayerComponent.class).fxInstance();
                    var tip = (ParticleEmitter) instance.object("plume" + FlightRig.PLUME_SEGMENTS);
                    context.put("halfLength", tip.transform().localPosition().z);
                    context.put("halfOpacity", tip.getRGBAColor().w);
                    wheel(1);
                }).serverTicks(5).screenshot("boost").step("exit boost", context -> {
                    ClientKeys.clearOverrides();
                    var arm = local().owner().findByName("Chase").getComponent(CameraComponent.class).arm();
                    Vector3f position = context.get("boomPosition");
                    arm.owner().transform().localPosition(position.x, position.y, position.z);
                    arm.targetArmLength = context.get("armLength");
                    arm.rotationLagSpeed = context.get("armLag");
                    context.check("boost plume attached", exhaust("burner") && exhaust("afterburner"));
                    for (String effect : new String[]{"burner", "afterburner"}) {
                        var player = local().owner().findByName(effect).getComponent(com.lowdragmc.entitystudio.client.fx.PhotonFxPlayerComponent.class);
                        var instance = player.fxInstance();
                        var emitter = (ParticleEmitter) instance.object(effect.equals("burner") ? "glow0" : "plume" + FlightRig.PLUME_SEGMENTS);
                        if (effect.equals("afterburner")) {
                            float length = emitter.transform().localPosition().z;
                            float opacity = emitter.getRGBAColor().w;
                            float rootAlpha = ((ParticleEmitter) instance.object("plume0")).getRGBAColor().w;
                            float middleAlpha = ((ParticleEmitter) instance.object("plume23")).getRGBAColor().w;
                            context.check("double full plume length", length > 4.4f && length <= 4.831f, 4.83f, length);
                            context.check("quadratic plume fade", middleAlpha < rootAlpha * 0.3f && middleAlpha > rootAlpha * 0.25f
                                    && opacity > 0 && opacity < rootAlpha * 0.03f);
                            var light = (ParticleEmitter) instance.object("light0");
                            context.check("plume radiance active", light.getRGBAColor().w > 0);
                            float previousAlpha = 1;
                            for (int index = 0; index < FlightRig.MACH_RINGS; index++) {
                                var ring = (ParticleEmitter) instance.object("mach" + index);
                                float alpha = ring.getRGBAColor().w;
                                context.check("attached fading Mach ring " + index, alpha > 0 && alpha < previousAlpha
                                        && Math.abs(ring.transform().localPosition().z - length * FlightRig.ringPosition(index)) < 0.001f);
                                previousAlpha = alpha;
                                var peak = (ParticleEmitter) instance.object("shock" + index + "_0");
                                var edge = (ParticleEmitter) instance.object("shock" + index + "_3");
                                context.check("Mach cell bright center " + index, peak.getRGBAColor().w > edge.getRGBAColor().w
                                        && edge.transform().localPosition().z > peak.transform().localPosition().z);
                            }
                            context.check("boost extends plume", length > context.<Float>get("halfLength") + 0.5f, "longer", length);
                            context.check("boost increases opacity slightly", opacity > context.<Float>get("halfOpacity") && opacity < 0.1f, "faint", opacity);
                        } else {
                            var heat = (ParticleEmitter) instance.object("heat0");
                            var end = (ParticleEmitter) instance.object("heat" + (FlightRig.HEAT_LAYERS - 1));
                            context.check("stacked exhaust refraction", heat.config.renderer.getMaterials().getFirst().getMaterial()
                                    instanceof com.lowdragmc.photon.client.gameobject.emitter.data.material.kila.KilaMaterial haze
                                    && haze.screenDistortion.stack && haze.screenDistortion.vectorOnly && haze.screenDistortion.keepForeground);
                            context.check("heat fades beyond flame", heat.getRGBAColor().w > end.getRGBAColor().w
                                    && end.transform().localPosition().z > 5);
                        }
                        int[] empty = {0};
                        instance.advance(820, tick -> {
                            if (emitter.getParticleAmount() == 0) empty[0]++;
                        });
                        context.check(effect + " continuous across two loops", empty[0] == 0 && emitter.getParticleAmount() == 1, 0, empty[0]);
                    }
                    var hud = com.dfdyz.esareosim.es.component.FlightKeys.flightHud();
                    var cells = hud.ui.rootElement.getChildren();
                    for (int row = 0; row < 3; row++) {
                        var title = cells.get(row * 2);
                        var value = cells.get(row * 2 + 1);
                        context.check("upper left HUD row " + row, title.getPositionX() == 9 && value.getPositionX() == 66
                                && title.getPositionY() == 9 + 13 * row && value.getPositionY() == title.getPositionY());
                    }
                    context.check("110 percent", local().afterburner() && Math.abs(local().throttle() - 1.1f) < 0.000001f, 1.1f, local().throttle());
                    var nozzle = pose(local().owner().getComponentInChildren(AnimationComponent.class), NOZZLE);
                    Quaternionf closed = context.get("closedNozzle");
                    context.check("afterburner opens nozzle", Math.abs(closed.dot(nozzle)) < 0.999999f);
                    wheel(-4);
                }).serverTicks(5).server("accelerate", context -> {
                    motion(context);
                    context.check("first decrease stops at 100 percent", ESEntityRuntime.find(context.player().getVehicle(), FlightComponent.class).throttle() == 1);
                }).step("afterburner cooling", context -> {
                    var plume = local().owner().findByName("afterburner").getComponent(com.lowdragmc.entitystudio.client.fx.PhotonFxPlayerComponent.class).fxInstance();
                    var chamber = (com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter) plume.object("chamber0");
                    context.check("chamber fades before stopping", local().throttle() == 1 && chamber.getRGBAColor().w > 0 && chamber.getRGBAColor().w < 0.75f, "0..0.75", chamber.getRGBAColor().w);
                }).serverTicks(22).server("takeoff roll", context -> {
                    motion(context);
                    var flight = ESEntityRuntime.find(context.player().getVehicle(), FlightComponent.class);
                    context.check("server owns physics", flight.movesInThePhysics() && flight.peekPrediction() != null);
                    context.check("throttle via movement intent", flight.throttle() > 0.95f);
                    context.check("forward motion", flight.owner().getComponent(RigidBodyComponent.class).getPhysicsLinearVelocity().z > 15);
                }).step("rotate", context -> {
                    NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Post.class, trace);
                    context.check("100 percent internal glow only", exhaust("burner") && !exhaust("afterburner"));
                    var nozzle = pose(local().owner().getComponentInChildren(AnimationComponent.class), NOZZLE);
                    Quaternionf closed = context.get("closedNozzle");
                    context.check("nozzle closed at 100 percent", local().throttle() == 1 && Math.abs(closed.dot(nozzle)) > 0.999999f);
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
                    cruise.aircraft = flight;
                    NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.ServerTickEvent.Post.class, cruise);
                }).serverTicks(80).server("gear up stability", context -> {
                    context.check("steady gear-up angular rates", cruise.samples >= 75 && cruise.peak < 0.05f, 0, cruise.peak);
                }).step("release gear key", context -> {
                    ClientKeys.clearOverrides();
                    wheel(2);
                }).serverTicks(60).server("start gear cycle", context -> {
                    context.check("afterburner cruise", cruise.aircraft.afterburner() && cruise.aircraft.speed() > 55);
                    cruise.cycling = true;
                })
                .step("deploy in cruise", context -> ClientKeys.hold(KeySpec.raw("key.keyboard.g"), 1)).serverTicks(5)
                .step("release after deployment", context -> ClientKeys.clearOverrides()).serverTicks(65)
                .server("verify deployment", context -> context.check("gear down in cruise", !cruise.aircraft.gearUp()))
                .step("retract in cruise", context -> ClientKeys.hold(KeySpec.raw("key.keyboard.g"), 1))
                .timeoutMs(20_000).serverTicks(240)
                .server("gear transition stability", context -> {
                    context.check("gear retracted in cruise", cruise.aircraft.gearUp());
                    context.check("smooth gear transition", cruise.transitionPeak < 0.01f, 0, cruise.transitionPeak);
                    context.check("progressive gear drag", cruise.speedStep < 0.1f, 0, cruise.speedStep);
                });
        for (boolean boosted : new boolean[]{true, false}) {
            if (!boosted) scenario.step("leave boost", context -> {
                trace.samplingRoll = true;
                wheel(-2);
            }).serverTicks(6)
                    .step("approach roll threshold", context -> wheel(-3)).serverTicks(86);
            scenario.server("roll test speed", context -> {
                float speed = cruise.previousSpeed * 3.6f;
                context.check("roll speed range", boosted ? speed > 270 : speed >= 225 && speed <= 245,
                        boosted ? ">270 km/h" : "225-245 km/h", speed);
                cruise.ripple = cruise.releasePeak = 0;
            });
            for (int direction : new int[]{1, -1, 0}) {
                scenario.server("start roll sample", context -> {
                    cruise.rollDirection = direction;
                    cruise.rollTick = 0;
                }).step("command roll " + direction, context -> {
                    ClientKeys.clearOverrides();
                    if (direction != 0) ClientKeys.hold(KeySpec.vanilla(direction > 0 ? "key.left" : "key.right"), 1);
                }).serverTicks(10).server("roll response", context -> {
                    if (direction != 0) context.check("prompt roll and reversal", cruise.previous.z * direction > 0.9f,
                            ">0.9 rad/s in commanded direction", cruise.previous.z);
                }).serverTicks(20);
            }
            scenario.server("roll stability", context -> {
                context.check("steady roll in both directions", cruise.ripple < 0.04f, "<0.04 rad/s per tick", cruise.ripple);
                context.check("roll settles after release", cruise.releasePeak < 0.08f, "<0.08 rad/s", cruise.releasePeak);
                cruise.rollTick = -1;
                if (!boosted) cruise.aircraft = null;
            });
        }
        scenario.step("restore cruise throttle", context -> wheel(3)).serverTicks(60).step("fine diagonal correction", context -> {
                    trace.samplingRoll = false;
                    input().setTargetAngles(input().targetYaw() + 1.5f, input().targetPitch() - 0.75f);
                    context.put("fineAim", input().target());
                }).serverTicks(10).server("fine heading response", context -> {
                    var flight = ESEntityRuntime.find(context.player().getVehicle(), FlightComponent.class);
                    Vector3f aim = context.get("fineAim");
                    var offset = flight.owner().levelRotation().transformInverse(new Vector3f(aim));
                    double error = Math.toDegrees(Math.atan2(Math.hypot(offset.x, offset.y), -offset.z));
                    context.check("fine heading responds in half a second", error < 0.55 && Math.abs(offset.y) < Math.sin(Math.toRadians(0.2)), "<0.55 degrees, vertical <0.2", error + " " + offset);
                }).serverTicks(30).server("fine heading alignment", context -> {
                    var flight = ESEntityRuntime.find(context.player().getVehicle(), FlightComponent.class);
                    Vector3f aim = context.get("fineAim");
                    var offset = flight.owner().levelRotation().transformInverse(new Vector3f(aim));
                    double error = Math.toDegrees(Math.atan2(Math.hypot(offset.x, offset.y), -offset.z));
                    context.check("fine heading converges in two seconds", error < 0.25, "<0.25 degrees", error + " " + offset);
                }).screenshot("climb").step("show aerodynamic centers", context -> context.mc().getEntityRenderDispatcher().setRenderHitBoxes(true))
                .frames(4).screenshot("aerodynamic_centers").step("toggle canopy and brake", context -> {
                    context.mc().getEntityRenderDispatcher().setRenderHitBoxes(false);
                    var root = local().owner();
                    context.check("pilot rendered in chase", trace.riderFrames > 2, ">2", trace.riderFrames);
                    context.check("rendered hips stay on seat", trace.maxDrift < 0.01, 0, trace.maxDrift);
                    var arm = root.findByName("Chase").getComponent(CameraComponent.class).arm();
                    context.check("chase arm follows driver pitch", arm.isPlaced() && arm.pitch() < -5, "below -5", arm.pitch());
                    context.check("gear latched", local().gearUp());
                    context.check("retracted gear inactive", !local().owner().findByName("LandingGear").isEnabled());
                    ClientKeys.clearOverrides();
                    ClientKeys.hold(KeySpec.raw("key.keyboard.h"), 1);
                    ClientKeys.hold(KeySpec.raw("key.keyboard.b"), 1);
                }).serverTicks(16).step("independent switches", context -> {
                    context.check("simultaneous controls", local().gearUp() && local().braking() && local().canopyOpen() && !local().wheelBraking());
                    var animation = local().owner().getComponentInChildren(AnimationComponent.class);
                    for (String bone : BONES) {
                        Quaternionf initial = context.get(bone);
                        context.check(bone + " animated", Math.abs(initial.dot(pose(animation, bone))) < 0.99999f);
                    }
                    Minecraft.getInstance().options.setCameraType(CameraType.FIRST_PERSON);
                }).ticks(5).screenshot("pilot").step("airborne free look", context -> {
                    context.put("airAim", input().target());
                    context.put("airNose", local().owner().levelRotation().transform(new Vector3f(0, 0, -1)));
                    ClientKeys.hold(KeySpec.raw("key.keyboard.c"), 1);
                    ClientMouse.offer(300, 0);
                }).frames(4).step("airborne view independent of nose", context -> {
                    Vector3f aim = context.get("airAim");
                    Vector3f nose = context.get("airNose");
                    var view = context.mc().gameRenderer.getMainCamera().rotation().transform(new Vector3f(0, 0, -1));
                    var forward = local().owner().levelRotation().transform(new Vector3f(0, 0, -1));
                    context.check("airborne look changes only view", aim.distance(input().target()) < 0.0001f
                            && aim.angle(view) > 0.5f && nose.angle(forward) < 0.1f);
                    ClientKeys.clearOverrides();
                }).frames(3).step("bank left and turn", context -> {
                    context.put("heldHeading", input().target());
                    ClientKeys.clearOverrides();
                    ClientKeys.hold(KeySpec.vanilla("key.left"), 1);
                    ClientKeys.hold(KeySpec.raw("key.keyboard.q"), 1);
                }).serverTicks(8).server("control response", context -> {
                    var vehicle = context.player().getVehicle();
                    var flight = ESEntityRuntime.find(vehicle, FlightComponent.class);
                    var body = flight.owner().getComponent(RigidBodyComponent.class).currentBody();
                    var rates = body.rotation(new Quaternionf()).transformInverse(body.angularVelocity(new org.joml.Vector3f()));
                    ESAerodynamicsSim.LOGGER.info("Eight tick body rates: {}", rates);
                    context.check("responsive left roll", rates.z > 0.9f, "above 0.9 rad/s", rates.z);
                    context.check("responsive left yaw", rates.y > 0.4f, "above 0.4 rad/s", rates.y);
                }).step("banked chase", context -> {
                    Vector3f held = context.get("heldHeading");
                    var direction = context.mc().gameRenderer.getMainCamera().rotation().transform(new Vector3f(0, 0, -1));
                    double drift = Math.toDegrees(direction.angle(held));
                    context.check("keyboard bank preserves mouse heading", held.distance(input().target()) < 0.0001f);
                    context.check("cockpit target stays centered during bank", drift < 0.1, 0, drift);
                    var animation = local().owner().getComponentInChildren(AnimationComponent.class);
                    Quaternionf rest = context.get("rudderRest");
                    var rudder = rest.difference(pose(animation, "方向舵"));
                    float angle = local().owner().getComponent(FlightRig.class).appliedRudder() - context.<Float>get("initialRudder");
                    float actual = (float) Math.toDegrees(2 * Math.atan2(rudder.y, rudder.w));
                    context.check("rudder follows tilted hinge in opposite sign", angle < 0 && Math.abs(actual + angle) < 1
                            && Math.abs(rudder.x) + Math.abs(rudder.z) < 0.001, -angle, actual);
                    context.mc().options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                }).frames(4).step("banked front view", context -> {
                    var camera = context.mc().gameRenderer.getMainCamera();
                    context.check("front view stays level", camera.isDetached() && Math.abs(CameraView.lensAngles(camera.rotation(), new Vector3f()).z) < 0.01);
                    context.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK);
                }).frames(4).step("opposite ES mappings", context -> {
                    var camera = context.mc().gameRenderer.getMainCamera();
                    float roll = CameraView.lensAngles(camera.rotation(), new Vector3f()).z;
                    context.check("banked chase stays level", Math.abs(roll) < 0.01, 0, roll);
                    context.check("both views sampled", trace.cockpitFrames > 2 && trace.chaseFrames > 2);
                    context.check("pilot tilts with banked seat", trace.maxTilt > 5 && trace.maxTiltError < 0.1, 0, trace.maxTiltError);
                    context.check("banked pilot stays seated", trace.maxDrift < 0.01, 0, trace.maxDrift);
                    ESAerodynamicsSim.LOGGER.info("Aircraft tilt error={} body render jump={} angular jump={} position jump={}", trace.maxTiltError, trace.maxBodyJump, trace.maxAngularJump, trace.maxJump);
                    context.check("airframe matches physics mover rotation", trace.maxBodyAngle < 0.01, 0, trace.maxBodyAngle);
                    context.check("airframe matches physics mover position", trace.maxBodyOffset < 0.001, 0, trace.maxBodyOffset);
                    context.check("continuous maneuver rotation", trace.maxAngularJump < 0.2, 0, trace.maxAngularJump);
                    ESAerodynamicsSim.LOGGER.info("Exhaust frames={} lit error={} unlit error={}", trace.exhaustFrames, trace.maxExhaustError, trace.maxUnlitError);
                    context.check("moving boost sampled", trace.exhaustFrames > 2, ">2", trace.exhaustFrames);
                    context.check("boost follows rendered nozzle", trace.maxExhaustError < 0.01, 0, trace.maxExhaustError);
                    context.check("no frame jumps", trace.maxJump < 0.12, 0, trace.maxJump);
                    context.check("camera tracks rendered anchor", trace.maxError < 0.01, 0, trace.maxError);
                    context.check("no roll across frames", trace.maxRoll < 0.01, 0, trace.maxRoll);
                    ClientKeys.clearOverrides();
                    ClientKeys.hold(KeySpec.vanilla("key.back"), 1);
                    ClientKeys.hold(KeySpec.vanilla("key.right"), 1);
                    ClientKeys.hold(KeySpec.raw("key.keyboard.e"), 1);
                }).serverTicks(12).server("reverse inputs", context -> {
                    motion(context);
                    var vehicle = context.player().getVehicle();
                    var flight = ESEntityRuntime.find(vehicle, FlightComponent.class);
                    var root = flight.owner();
                    context.check("S pitches down", root.findByName("ForeLeft").getComponent(AerodynamicSurfaceComponent.class).getDeflection() < 0);
                    context.check("D reverses roll", root.findByName("Left-BACK").getComponent(AerodynamicSurfaceComponent.class).getDeflection()
                            > root.findByName("Right-BACK").getComponent(AerodynamicSurfaceComponent.class).getDeflection());
                    context.check("E reverses rudder", root.findByName("Fin").getComponent(AerodynamicSurfaceComponent.class).getDeflection() > 0);
                    var body = root.getComponent(RigidBodyComponent.class).currentBody();
                    var rates = body.rotation(new Quaternionf()).transformInverse(body.angularVelocity(new Vector3f()));
                    ESAerodynamicsSim.LOGGER.info("Reverse body rates: {}", rates);
                    context.check("responsive pitch down", rates.x < -0.45f, "below -0.45 rad/s", rates.x);
                    context.check("D reverses body roll", rates.z < -0.6f, "below -0.6 rad/s", rates.z);
                    context.check("E turns right", rates.y < 0);
                }).step("release and hold current heading", context -> {
                    ClientKeys.clearOverrides();
                    var forward = local().owner().levelRotation().transform(new Vector3f(0, 0, -1));
                    input().setTargetAngles((float) Math.toDegrees(Math.atan2(-forward.x, forward.z)),
                            (float) -Math.toDegrees(Math.asin(Math.clamp(forward.y, -1f, 1f))));
                }).serverTicks(32).server("settle", context -> {
                    var vehicle = context.player().getVehicle();
                    var flight = ESEntityRuntime.find(vehicle, FlightComponent.class);
                    var body = flight.owner().getComponent(RigidBodyComponent.class).currentBody();
                    float spin = body.angularVelocity(new Vector3f()).length();
                    context.check("rates settle after releasing controls", spin < 0.25f, "below 0.25 rad/s", spin);
                }).step("reduce below idle in flight", context -> wheel(-30)).serverTicks(5).server("idle", context -> {
                    var vehicle = context.player().getVehicle();
                    var flight = ESEntityRuntime.find(vehicle, FlightComponent.class);
                    context.check("airborne throttle stops at zero", flight.throttle() == 0 && !flight.wheelsDownOnGround() && !flight.wheelBraking());
                }).step("power before exit", context -> wheel(12)).serverTicks(6).server("exit", context -> {
                    var vehicle = context.player().getVehicle();
                    var flight = ESEntityRuntime.find(vehicle, FlightComponent.class);
                    var saved = ESStateSync.capture(List.of(flight));
                    var loaded = new FlightComponent();
                    context.check("restore ES flight state", ESStateSync.restore(List.of(loaded), saved));
                    context.check("switches survive reload", loaded.gearUp() && loaded.canopyOpen() && loaded.braking() && !loaded.wheelBraking());
                    context.check("saved power survives without unattended thrust", Math.abs(flight.throttle() - 0.6f) < 0.001f && loaded.throttle() == 0
                            && ESStateSync.capture(List.of(loaded)).getCompound("0").getFloat("throttle") == flight.throttle());
                    context.player().stopRiding();
                    context.check("exit clears saved throttle", ESStateSync.capture(List.of(flight)).getCompound("0").getFloat("throttle") == 0);
                    context.check("no stale driver", vehicle.getControllingPassenger() == null);
                    context.check("engine idle on exit", flight.throttle() == 0);
                    context.put("savedFlight", saved);
                }).ticks(5).server("reload before boarding", context -> {
                    var vehicle = context.level().getEntity(context.<Integer>get("plane"));
                    var flight = ESEntityRuntime.find(vehicle, FlightComponent.class);
                    ESStateSync.restore(List.of(flight), context.get("savedFlight"));
                    context.check("empty aircraft stays idle", flight.throttle() == 0);
                    context.player().startRiding(vehicle, true);
                }).serverTicks(12).server("resumed pilot", context -> {
                    var flight = ESEntityRuntime.find(context.player().getVehicle(), FlightComponent.class);
                    context.check("pilot resumes saved power and switches", Math.abs(flight.throttle() - 0.6f) < 0.001f && flight.gearUp() && flight.canopyOpen() && flight.braking());
                    context.player().stopRiding();
                    context.check("resumed pilot cuts power on exit", flight.throttle() == 0);
                }).ticks(5).step("release context", context -> {
                    context.check("front view restored after manual camera changes", context.mc().options.getCameraType() == CameraType.THIRD_PERSON_FRONT);
                    context.check("vehicle input removed", !ESInputRuntime.get().isPushed(context.get("context")));
                    context.check("vanilla wheel restored", !wheel(1));
                });
    }
}
