package com.dfdyz.esareosim.es.component;

import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.runtime.entity.Rideable;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.DismountHelper;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class SeatComponent extends ESComponent implements Rideable {
    public static final String TYPE = "es_areo_sim:seat";
    private static final int EMPTY = -1;
    @Configurable(name = "es_areo_sim.flight.exit")
    public ESObjectRef exit = new ESObjectRef();
    @Configurable(name = "es_areo_sim.flight.turn_look")
    public boolean turnLookWithBody = true;
    private int occupant = EMPTY;
    private transient int lastOccupant = EMPTY;
    private transient int heard = EMPTY;
    private transient float lastYaw = Float.NaN;
    private transient boolean ticked;
    int session;
    float initialThrottle;
    int initialSwitches;

    @Override
    public String type() { return TYPE; }

    @Override
    public boolean replicatesByDefault() { return true; }

    @Override
    protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
        super.defineState(builder);
        builder.as(SeatComponent.class).varInt("occupant", ESStateField.NET, seat -> seat.occupant + 1,
                (seat, value) -> seat.setOccupant(seat.heard = value - 1))
                .varInt("session", ESStateField.NET, seat -> seat.session, (seat, value) -> seat.session = value)
                .f32("initialThrottle", ESStateField.NET, seat -> seat.initialThrottle, (seat, value) -> seat.initialThrottle = value)
                .varInt("initialSwitches", ESStateField.NET, seat -> seat.initialSwitches, (seat, value) -> seat.initialSwitches = value);
    }

    @Override
    public void updateTick(float seconds) {
        if (level() == null || level().isClientSide()) return;
        if (ticked && occupant != EMPTY && session == 0) {
            var flight = owner().root().getComponent(FlightComponent.class);
            if (flight == null) return;
            initialThrottle = flight.frame().commandedThrottle;
            initialSwitches = flight.frame().switches & FlightIntent.SWITCHES;
            session = java.util.concurrent.ThreadLocalRandom.current().nextInt(1, Integer.MAX_VALUE);
            markStateDirty();
        }
        ticked = true;
    }

    public int occupantId() { return occupant; }

    private void setOccupant(int rider) {
        if (occupant == rider) return;
        lastOccupant = rider == EMPTY ? occupant : EMPTY;
        occupant = rider;
        if (rider == EMPTY) session = 0;
        lastYaw = Float.NaN;
        markStateDirty();
    }

    public boolean board(Entity vehicle, Player rider) {
        if (rider.isPassenger() || rider.isSpectator() || !canAddPassenger(vehicle, rider)) return false;
        return vehicle.level().isClientSide() || rider.startRiding(vehicle, true);
    }

    @Override
    public Boolean canAddPassenger(Entity vehicle, Entity passenger) {
        return vehicle == hostEntity() && occupant == EMPTY && passenger instanceof Player;
    }

    @Override
    public void passengerAdded(Entity vehicle, Entity passenger) {
        if (occupant == EMPTY) setOccupant(passenger.getId());
    }

    @Override
    public void passengerRemoved(Entity vehicle, Entity passenger) {
        if (occupant != passenger.getId() || vehicle.level().isClientSide && heard == occupant) return;
        setOccupant(EMPTY);
        var flight = owner().root().getComponent(FlightComponent.class);
        if (flight != null && !vehicle.level().isClientSide()) flight.releaseControls();
    }

    @Override
    public LivingEntity controllingPassenger(Entity vehicle) {
        if (occupant == EMPTY || !vehicle.isVehicle()) return null;
        var rider = vehicle.level().getEntity(occupant);
        return rider instanceof Player player && vehicle.hasPassenger(player) ? player : null;
    }

    Quaternionf facing(float partial) {
        return owner().levelRotation(partial).rotateY((float) Math.toRadians(PrefabInstance.MODEL_HALF_TURN));
    }

    @Override
    public Quaternionf riderRotation(Entity vehicle, Entity passenger) {
        return occupant == passenger.getId() ? facing(1) : null;
    }

    private Vec3 seatedFeet(Entity vehicle, Entity passenger, float partial) {
        var hips = passenger.getVehicleAttachmentPoint(vehicle);
        var up = facing(partial).transform(new Vector3f(0, (float) hips.y, 0));
        return owner().levelPosition(partial).subtract(hips.x + up.x, up.y, hips.z + up.z);
    }

    Vec3 riderRenderOffset(Entity passenger, float partial) {
        Vec3 drawn = new Vec3(passenger.xOld, passenger.yOld, passenger.zOld).lerp(passenger.position(), partial);
        return seatedFeet(passenger.getVehicle(), passenger, partial).subtract(drawn);
    }

    @Override
    public boolean positionRider(Entity vehicle, Entity passenger, Entity.MoveFunction place) {
        if (occupant == EMPTY) passengerAdded(vehicle, passenger);
        if (occupant != passenger.getId()) return false;
        var feet = seatedFeet(vehicle, passenger, 1);
        place.accept(passenger, feet.x, feet.y, feet.z);
        var angles = Orientation.yawPitchRollOf(facing(1), new Vector3f());
        if (passenger instanceof LivingEntity living) living.setYBodyRot(angles.x);
        if (Float.isNaN(lastYaw)) {
            passenger.yRotO = angles.x;
            passenger.setYRot(angles.x);
            passenger.setYHeadRot(angles.x);
            passenger.xRotO = angles.y;
            passenger.setXRot(angles.y);
        } else if (turnLookWithBody) {
            float turned = Mth.wrapDegrees(angles.x - lastYaw);
            passenger.setYRot(passenger.getYRot() + turned);
            passenger.setYHeadRot(passenger.getYHeadRot() + turned);
        }
        lastYaw = angles.x;
        return true;
    }

    @Override
    public Vec3 dismountLocation(Entity vehicle, LivingEntity passenger) {
        if (passenger.getId() != occupant && passenger.getId() != lastOccupant) return null;
        var door = exit.resolve(owner().root());
        if (door != null) {
            var at = door.levelPosition();
            var found = roomAt(vehicle, passenger, at.x, Math.min(at.y, vehicle.getBoundingBox().minY), at.z);
            if (found != null) return found;
        }
        var right = facing(1).transform(new Vector3f(-1, 0, 0));
        var at = owner().levelPosition();
        var offset = at.subtract(vehicle.position());
        double side = offset.x * right.x + offset.z * right.z >= 0 ? 1 : -1;
        double reach = (vehicle.getBbWidth() + passenger.getBbWidth()) / 2.0 + 1e-5;
        for (double direction : new double[]{side, -side}) {
            var found = roomAt(vehicle, passenger, at.x + right.x * direction * reach,
                    vehicle.getBoundingBox().minY, at.z + right.z * direction * reach);
            if (found != null) return found;
        }
        return null;
    }

    private static Vec3 roomAt(Entity vehicle, LivingEntity rider, double lateral, double fromY, double longitudinal) {
        double top = vehicle.getBoundingBox().maxY + 0.75;
        for (var pose : rider.getDismountPoses()) {
            var cursor = BlockPos.containing(lateral, fromY, longitudinal).mutable();
            do {
                double floor = vehicle.level().getBlockFloorHeight(cursor);
                if (cursor.getY() + floor > top) break;
                if (DismountHelper.isBlockFloorValid(floor)) {
                    var feet = new Vec3(lateral, cursor.getY() + floor, longitudinal);
                    if (DismountHelper.canDismountTo(vehicle.level(), rider, rider.getLocalBoundsForPose(pose).move(feet))) {
                        rider.setPose(pose);
                        return feet;
                    }
                }
                cursor.move(net.minecraft.core.Direction.UP);
            } while (cursor.getY() < top);
        }
        return null;
    }
}
