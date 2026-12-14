package com.dfdyz.esareosim.es.component;

import com.dfdyz.esareosim.ESAerodynamicsSim;
import com.lowdragmc.entitystudio.core.rpc.*;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.runtime.entity.Rideable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.*;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.DismountHelper;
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
public final class FlightComponent extends ESComponent implements Rideable {
    public static final String SOURCE = "96c4ac21-a117-43b0-a4c4-184229be350a";
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(ESAerodynamicsSim.MODID, "j10c");
    private static final String TYPE = ESAerodynamicsSim.MODID + ":flight";
    private transient ESObject seat;
    private transient ESObject gearGroup;
    private final transient Vector3d drawnPosition = new Vector3d();
    private final transient Vector3d frameSample = new Vector3d();
    private final transient Vector3f frameVelocity = new Vector3f();
    private transient Vec3 renderOffset = Vec3.ZERO;
    private transient boolean tracking;
    private transient RigidBodyComponent rigid;
    private transient AerodynamicSurfaceComponent left, right, foreLeft, foreRight, fin;
    private transient int keys, switches, timeout;
    private transient float throttle;
    private transient int epoch = -1;
    @Configurable(name = "es_areo_sim.flight.seat")
    private ESObjectRef pilot = new ESObjectRef();
    @Configurable(name = "es_areo_sim.flight.exit")
    private ESObjectRef exit = new ESObjectRef();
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
    private final transient Vector3f heading = new Vector3f();
    private final transient Vector3f panels = new Vector3f();
    private transient float rudder;

    @Configurable(name = "es_areo_sim.flight.boundary")
    @ConfigNumber(range = {0, 80})
    public float boundary = 10;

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

    @Configurable(name = "es_areo_sim.flight.wheel")
    @ConfigNumber(range = {0.1, 25})
    public float wheelSensitivity = 5;

    @Configurable(name = "es_areo_sim.flight.wing_limit") @ConfigNumber(range = {1, 35})
    public float wingLimit = 15;
    @Configurable(name = "es_areo_sim.flight.canard_limit") @ConfigNumber(range = {1, 35})
    public float canardLimit = 30;
    @Configurable(name = "es_areo_sim.flight.rudder_limit") @ConfigNumber(range = {1, 35})
    public float rudderLimit = 15;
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
        ESComponents.register(ESComponentType.of(FlightCameraComponent.TYPE, FlightCameraComponent::new)
                .displayName("es_areo_sim.flight.camera").category(ESComponentType.RENDERING).disallowMultiple());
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
                    return Rideable.of(plane) instanceof FlightComponent flight && flight.board(plane, player) ? 1 : 0;
                })));
        NeoForge.EVENT_BUS.addListener(PlayerInteractEvent.EntityInteract.class, event -> {
            Entity plane = event.getTarget();
            if (!(Rideable.of(plane) instanceof FlightComponent flight) || event.getEntity().isShiftKeyDown()) return;
            if (!flight.board(plane, event.getEntity())) return;
            event.setCancellationResult(InteractionResult.sidedSuccess(plane.level().isClientSide()));
            event.setCanceled(true);
        });
    }

    private boolean board(Entity vehicle, Player rider) {
        if (rider.isPassenger() || rider.isSpectator() || !canAddPassenger(vehicle, rider)) return false;
        return vehicle.level().isClientSide() || rider.startRiding(vehicle, true);
    }

    @Override
    public String type() { return TYPE; }

    @Override
    public boolean replicatesByDefault() { return true; }

    @Override
    protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
        super.defineState(builder);
        builder.as(FlightComponent.class)
                .vec3f("panels", ESStateField.NET, plane -> plane.panels)
                .f32("rudder", ESStateField.NET, plane -> plane.rudder, (plane, value) -> plane.rudder = value)
                .varInt("switches", ESStateField.NET | ESStateField.SAVE, plane -> plane.switches, (plane, value) -> plane.switches = value)
                .f32("throttle", ESStateField.NET, plane -> plane.throttle, (plane, value) -> plane.throttle = value);
    }

    @Override
    protected void defineRpcs(ESRpcSchema.Builder<ESComponent> builder) {
        builder.as(FlightComponent.class).server("controls", RpcArgs.of(RpcArgTypes.INT, RpcArgTypes.VEC3),
                (plane, args, call) -> {
                    plane.heading.set((Vector3f) args[1]).normalize();
                    plane.receive((int) args[0]);
                }, (plane, args, call) -> ((int) args[0] & ~2047) == 0 && plane.hostEntity() != null
                        && plane.hostEntity().isVehicle() && args[1] instanceof Vector3f vector
                        && Math.abs(vector.lengthSquared() - 1) < 0.01f)
                .server("wheel", RpcArgs.of(RpcArgTypes.FLOAT),
                        (plane, args, call) -> {
                            plane.throttle = HeadingControl.throttle(plane.throttle, (float) args[0], plane.wheelSensitivity);
                            plane.timeout = 12;
                            plane.markStateDirty();
                        }, (plane, args, call) -> plane.hostEntity() != null && plane.hostEntity().isVehicle()
                                && Math.abs((float) args[0]) <= 120);
    }

    private void receive(int mask) {
        int toggled = mask & (256 | 512 | 1024);
        switches ^= toggled;
        if (toggled != 0) markStateDirty();
        keys = mask;
        timeout = 12;
    }

    @ScriptCallable(pure = true)
    public float throttle() { return throttle; }
    @ScriptCallable(pure = true)
    public boolean afterburner() { return throttle > 1; }
    float deflection(int index) {
        return index == 3 ? rudder : panels.get(index);
    }
    @ScriptCallable(pure = true)
    public boolean gearUp() { return (switches & 256) != 0; }
    @ScriptCallable(pure = true)
    public boolean canopyOpen() { return (switches & 512) != 0; }
    @ScriptCallable(pure = true)
    public boolean braking() { return (switches & 1024) != 0; }
    @ScriptCallable(pure = true)
    public int speed() { return rigid == null ? 0 : Math.round(rigid.getPhysicsLinearVelocity().length()); }

    public void bindAircraft(ESObject seat, ESObject door, RigidBodyComponent body, AerodynamicSurfaceComponent left,
                             AerodynamicSurfaceComponent right, AerodynamicSurfaceComponent foreLeft,
                             AerodynamicSurfaceComponent foreRight, AerodynamicSurfaceComponent fin) {
        pilot.set(seat);
        exit.set(door);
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
        resolveAircraft();
    }

    private void resolveAircraft() {
        var root = owner().root();
        epoch = root.structureEpoch();
        seat = pilot.resolve(root);
        gearGroup = landingGear.resolve(root);
        rigid = bodyRef.resolve(root) instanceof RigidBodyComponent body ? body : null;
        left = panel(leftRef);
        right = panel(rightRef);
        foreLeft = panel(foreLeftRef);
        foreRight = panel(foreRightRef);
        fin = panel(finRef);
    }

    private AerodynamicSurfaceComponent panel(ESComponentRef ref) {
        return ref.resolve(owner().root()) instanceof AerodynamicSurfaceComponent surface ? surface : null;
    }

    @Override
    public void onDisable() {
        tracking = false;
        renderOffset = Vec3.ZERO;
        control.reset();
        heading.zero();
        keys = timeout = 0;
        throttle = 0;
    }

    @Override
    public Boolean canAddPassenger(Entity vehicle, Entity passenger) {
        return seat != null && passenger instanceof Player && !vehicle.isVehicle();
    }

    @Override
    public LivingEntity controllingPassenger(Entity vehicle) {
        return vehicle.getFirstPassenger() instanceof Player pilot ? pilot : null;
    }

    @Override
    public boolean positionRider(Entity vehicle, Entity passenger, Entity.MoveFunction place) {
        if (seat == null) return false;
        Vec3 position = seatedFeet(vehicle, passenger, 1f);
        place.accept(passenger, position.x, position.y, position.z);
        if (passenger instanceof LivingEntity living) {
            living.setYBodyRot(Orientation.yawPitchRollOf(riderRotation(vehicle, passenger), new Vector3f()).x);
        }
        return true;
    }

    private Vec3 seatedFeet(Entity vehicle, Entity passenger, float partial) {
        var hips = passenger.getVehicleAttachmentPoint(vehicle);
        var up = seat.levelRotation(partial).transform(new Vector3f(0, (float) hips.y, 0));
        return seat.levelPosition(partial).subtract(hips.x + up.x, up.y, hips.z + up.z);
    }

    public Vec3 riderRenderOffset(Entity passenger, float partial) {
        if (seat == null || passenger.getVehicle() == null) return Vec3.ZERO;
        Vec3 drawn = new Vec3(passenger.xOld, passenger.yOld, passenger.zOld).lerp(passenger.position(), partial);
        return seatedFeet(passenger.getVehicle(), passenger, partial).add(renderOffset).subtract(drawn);
    }

    public Vec3 renderOffset() { return renderOffset; }

    @Override
    public void updateFrame(float seconds) {
        var body = rigid == null ? null : rigid.currentBody();
        if (body == null || !body.isValid()) {
            tracking = false;
            renderOffset = Vec3.ZERO;
            return;
        }
        body.renderPosition(FrameTime.partialTicks(), frameSample);
        body.linearVelocity(frameVelocity);
        if (!tracking || seconds > 0.2f || drawnPosition.distanceSquared(frameSample) > 256) {
            drawnPosition.set(frameSample);
            tracking = true;
        } else if (seconds > 0) {
            drawnPosition.add(frameVelocity.x * seconds, frameVelocity.y * seconds, frameVelocity.z * seconds);
            drawnPosition.lerp(frameSample, -Math.expm1(-seconds / 0.08));
        }
        renderOffset = new Vec3(drawnPosition.x - frameSample.x, drawnPosition.y - frameSample.y, drawnPosition.z - frameSample.z);
    }

    @Override
    public Quaternionf riderRotation(Entity vehicle, Entity passenger) {
        return (seat == null ? owner() : seat).levelRotation().rotateY((float) Math.PI);
    }

    @Override
    public Vec3 dismountLocation(Entity vehicle, LivingEntity passenger) {
        var door = exit.resolve(owner().root());
        if (door == null) return null;
        var anchor = door.levelPosition();
        var pivot = seat == null ? vehicle.position() : seat.levelPosition();
        var opposite = new Vec3(2 * pivot.x - anchor.x, anchor.y, 2 * pivot.z - anchor.z);
        for (var side : new Vec3[]{anchor, opposite}) {
            for (var pose : passenger.getDismountPoses()) {
                for (int step = -1; step <= 1; step++) {
                    var block = BlockPos.containing(side.x, side.y + step, side.z);
                    double floor = vehicle.level().getBlockFloorHeight(block);
                    if (!DismountHelper.isBlockFloorValid(floor)) continue;
                    var feet = new Vec3(side.x, block.getY() + floor, side.z);
                    if (DismountHelper.canDismountTo(vehicle.level(), passenger, passenger.getLocalBoundsForPose(pose).move(feet))) {
                        passenger.setPose(pose);
                        return feet;
                    }
                }
            }
        }
        return vehicle.level().noCollision(passenger, passenger.getLocalBoundsForPose(passenger.getPose()).move(anchor)) ? anchor : null;
    }

    @Override
    public void passengerRemoved(Entity vehicle, Entity passenger) {
        var input = owner().getComponent(FlightInputComponent.class);
        if (input != null) input.resetAim();
        heading.zero();
        keys = timeout = 0;
        throttle = 0;
        markStateDirty();
    }

    private int axis(int positive, int negative) {
        return ((keys & positive) != 0 ? 1 : 0) - ((keys & negative) != 0 ? 1 : 0);
    }

    private void applyPanels() {
        left.setDeflection(panels.x);
        right.setDeflection(panels.y);
        foreLeft.setDeflection(panels.z);
        foreRight.setDeflection(panels.z);
        fin.setDeflection(rudder);
    }

    @Override
    public void updateTick(float seconds) {
        if (epoch != owner().root().structureEpoch()) resolveAircraft();
        if (gearGroup != null) gearGroup.setEnabled(!gearUp());
        Entity host = hostEntity();
        if (host == null || rigid == null || left == null || right == null || foreLeft == null || foreRight == null || fin == null) return;
        if (host.level().isClientSide()) {
            applyPanels();
            var input = owner().getComponent(FlightInputComponent.class);
            if (input != null && input.isActive() && input.steeredHere()) {
                input.send(this);
                FlightKeys.status(this, (Player) host.getControllingPassenger());
            }
            return;
        }
        if (timeout > 0) timeout--;
        if (timeout == 0 || !host.isVehicle()) {
            heading.zero();
            keys = 0;
            if (throttle != 0) {
                throttle = 0;
                markStateDirty();
            }
        }
        var body = rigid.currentBody();
        if (body == null || !body.isValid()) return;
        var rotation = body.rotation(new Quaternionf());
        var velocity = rotation.transformInverse(body.linearVelocity(new Vector3f()));
        var rates = rotation.transformInverse(body.angularVelocity(new Vector3f()));
        boolean ground = false;
        if (!gearUp()) {
            var origin = body.position(new Vector3d());
            ground = suspension(origin, rotation, 0, struts.z);
            ground |= suspension(origin, rotation, -struts.x, struts.y);
            ground |= suspension(origin, rotation, struts.x, struts.y);
        }
        float speed = Math.max(0, -velocity.z);
        float authority = Math.min(1, speed / 16);
        var demand = heading.lengthSquared() > 0
                ? HeadingControl.steer(rotation.transformInverse(heading, new Vector3f()), rates,
                        Math.clamp(boundary, 0f, 80f), Math.clamp(lead, 1f, 90f), ground)
                : new HeadingControl.Demand(0, 0, 0);
        float limit = control.authority(rotation, velocity, seconds, Math.max(5, alphaLimit), Math.clamp(loadLimit, 2f, 20f), gravity);
        float pitch = ((keys & 12) != 0 ? axis(4, 8) : demand.pitch()) * limit;
        float bank = ((keys & 48) != 0 ? axis(16, 32) : demand.roll()) * limit;
        float turn = ((keys & 192) != 0 ? axis(64, 128) : demand.yaw()) * limit;
        float trim = Math.clamp(36 * 36 / Math.max(1, speed * speed), 0.12f, 1f) * authority;
        float wingTrim = 1.5f * trim;
        float foreTrim = 4f * trim;
        float step = Math.clamp(slewRate, 1f, 360f) * seconds;
        float previousRudder = rudder;
        var previous = new Vector3f(panels);
        panels.set(HeadingControl.slew(panels.x, wingTrim - bank * wingLimit, wingLimit + 7, step),
                HeadingControl.slew(panels.y, wingTrim + bank * wingLimit, wingLimit + 7, step),
                HeadingControl.slew(panels.z, foreTrim + pitch * canardLimit, Math.min(45, canardLimit + 12), step));
        rudder = HeadingControl.slew(rudder, -turn * rudderLimit, rudderLimit, step);
        applyPanels();
        if (!panels.equals(previous) || rudder != previousRudder) markStateDirty();
        pitch = Math.clamp((panels.z - foreTrim) / Math.max(1, canardLimit), -1f, 1f);
        bank = (panels.y - panels.x) / (2 * Math.max(1, wingLimit));
        turn = -rudder / Math.max(1, rudderLimit);
        float drag = 0.003f + (gearUp() ? 0 : 0.002f) + (braking() ? 0.009f : 0);
        float thrust = thrustAcceleration * Math.min(1, throttle) + boostAcceleration * 10 * Math.max(0, throttle - 1);
        var acceleration = new Vector3f(-velocity.x * 1.8f, 0, -thrust - velocity.z * velocity.length() * drag);
        if (ground && (braking() || throttle == 0)) acceleration.z -= Math.clamp(velocity.z * 8, -9f, 9f);
        rigid.addForce(acceleration.rotate(rotation).add(0, -gravity, 0), true);
        var torque = new Vector3f(pitch * 2.6f * authority, turn * 1.8f, bank * 4 * authority).fma(-3.5f, rates);
        rigid.addTorqueInRadians(torque.rotate(rotation), true);
    }

    private boolean suspension(Vector3d origin, Quaternionf rotation, float lateral, float aft) {
        var offset = rotation.transform(new Vector3f(lateral, strutHeight, aft));
        var up = rotation.transformUnitPositiveY(new Vector3f());
        var start = new Vec3(origin.x + offset.x, origin.y + offset.y, origin.z + offset.z);
        var end = start.add(-reach * up.x, -reach * up.y, -reach * up.z);
        var hit = level().clip(new ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, hostEntity()));
        if (hit.getType() != HitResult.Type.BLOCK) return false;
        var point = new Vector3d(start.x, start.y, start.z);
        float compression = reach - (float) start.distanceTo(hit.getLocation());
        float vertical = rigid.getPhysicsLinearVelocityAtPoint(point).dot(up);
        float force = Math.clamp(compression * spring - vertical * damper, 0f, 22f) * rigid.getMass();
        rigid.addForceAtLocation(up.mul(force), point);
        return true;
    }
}
