package com.dfdyz.esareosim.es.component;

import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.runtime.movement.EntityMovementTarget;
import com.lowdragmc.entitystudio.runtime.movement.PhysicsBodyTarget;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.physics.Body;
import net.minecraft.world.entity.Entity;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

final class FlightPhysicsTarget extends PhysicsBodyTarget implements RigidBodyComponent.MoverHold, LevelPhysics.TickListener {
    private final FlightComponent flight;
    private final Entity entity;
    private final EntityMovementTarget looks;
    private final RigidBodyComponent rigid;
    private final LevelPhysics physics;
    private Body body;
    private boolean prepared;
    private boolean destroyed;

    private FlightPhysicsTarget(FlightComponent flight, Entity entity, RigidBodyComponent rigid, LevelPhysics physics) {
        this.flight = flight;
        this.entity = entity;
        this.looks = new EntityMovementTarget(entity);
        this.rigid = rigid;
        this.physics = physics;
    }

    static FlightPhysicsTarget create(FlightComponent flight, Entity entity) {
        var rigid = RigidBodyComponent.rootOf(flight);
        LevelPhysics physics;
        try {
            physics = LevelPhysics.of(entity.level());
        } catch (WrongThreadException wrong) {
            return null;
        }
        if (physics == null || rigid == null) return null;
        var target = new FlightPhysicsTarget(flight, entity, rigid, physics);
        target.body = rigid.takeForMover(target);
        if (target.body == null) return null;
        physics.addTickListener(target);
        return target;
    }

    public Body body() { return body; }
    public Entity entity() { return entity; }
    public LevelPhysics physics() { return physics; }
    public boolean isFor(Entity host) {
        return !destroyed && entity == host && rigid.isHeldBy(this) && rigid.currentBody() == body
                && LevelPhysics.existing(host.level()) == physics;
    }

    public void destroy() {
        if (destroyed) return;
        destroyed = true;
        physics.removeTickListener(this);
        rigid.giveBack(this);
    }

    protected void pull(MoveState state, boolean turnsWithGround) {
        var position = body.position(new Vector3d());
        entity.setPos(position.x, position.y, position.z);
        body.linearVelocity(state.velocity);
        entity.setDeltaMovement(state.velocity.x / 20f, state.velocity.y / 20f, state.velocity.z / 20f);
        var facing = body.rotation(new Quaternionf()).rotateY((float) Math.PI).normalize();
        var angles = Orientation.yawPitchRollOf(facing, new Vector3f());
        state.yaw = angles.x;
        state.pitch = angles.y;
        state.roll = angles.z;
        prepared = false;
    }

    void prepare(FlightIntent input, float seconds) {
        prepared = flight.prepare(input, seconds);
    }

    public void beforeStep(LevelPhysics scene, int step, float seconds) {
        if (prepared && isFor(entity)) flight.applyForces(body, step == 0);
    }

    public void afterSteps(LevelPhysics scene) { prepared = false; }

    protected void drive(MoveState state, boolean groundMode) {}
    protected void push(float vx, float vy, float vz) {
        float mass = body.mass();
        body.applyLinearImpulseToCenter(mass * vx, mass * vy, mass * vz);
    }
    protected void holdStill() { prepared = false; }
    private enum Snapshot implements Memo { BODY }
    protected Memo remember(Memo into) { return Snapshot.BODY; }
    protected void rewind(Memo memo) { prepared = false; }
    protected void keepTheBody() { prepared = false; }

    public void teleportTo(double x, double y, double z) {
        body.setTransform(x, y, z, body.rotation(new Quaternionf()), true);
        looks.teleportTo(x, y, z);
    }
    public void sweep(Vector3f delta, SweepResult out) { looks.sweep(delta, out); }
    public double x() { return entity.getX(); }
    public double y() { return entity.getY(); }
    public double z() { return entity.getZ(); }
    public float yaw() { return looks.yaw(); }
    public float pitch() { return looks.pitch(); }
    public float bodyYaw() { return looks.bodyYaw(); }
    public void setLookRotation(float yaw, float pitch) { looks.setLookRotation(yaw, pitch); }
    public void setBodyOrientation(float yaw, float pitch, float roll) { looks.setBodyOrientation(yaw, pitch, roll); }
}
