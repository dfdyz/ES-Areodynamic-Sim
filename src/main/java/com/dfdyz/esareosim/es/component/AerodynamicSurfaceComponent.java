package com.dfdyz.esareosim.es.component;

import com.dfdyz.esareosim.ESAerodynamicsSim;
import com.dfdyz.esareosim.es.editor.widget.AerodynamicEnvelopeConfigurator;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.util.Rotations;
import com.lowdragmc.entitystudio.runtime.physics.LevelPhysicsScene;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsScene;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyType;
import java.util.List;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

@ScriptClass(category = "es_movement")
public final class AerodynamicSurfaceComponent extends ESComponent implements PhysicsScene.Participant {
    public static final String TYPE = ESAerodynamicsSim.MODID + ":aerodynamic_surface";

    public static void register() {
        ESComponents.register(ESComponentType.of(TYPE, AerodynamicSurfaceComponent::new)
                .displayName("es_areo_sim.aerodynamic_surface")
                .category(ESComponentType.MOVEMENT)
                .tickOrder(ESComponentType.TickOrder.COLLISION));
    }

    @Configurable(name = "es_areo_sim.span")
    @ConfigNumber(range = {0.1, 12})
    public float span = 1;

    @Configurable(name = "es_areo_sim.chord")
    @ConfigNumber(range = {0.1, 17})
    public float chord = 1;

    @Configurable(name = "es_areo_sim.incidence")
    @ConfigNumber(range = {-45, 45})
    public float incidence;

    @Configurable(name = "es_areo_sim.deflection")
    @ConfigNumber(range = {-45, 45})
    private float deflection;

    @Configurable(name = "es_areo_sim.stall")
    @ConfigNumber(range = {5, 45})
    public float stallAngle = 18;

    @Configurable(name = "es_areo_sim.damping")
    @ConfigNumber(range = {0, 3})
    public float damping = 0.45f;

    @Configurable(name = "es_areo_sim.drag")
    @ConfigNumber(range = {0, 0.5})
    public float baseDrag = 0.024f;

    @Configurable(name = "es_areo_sim.gain")
    @ConfigNumber(range = {0, 2})
    public float liftGain = 1;

    @Configurable(name = "es_areo_sim.altitude_scale")
    @ConfigNumber(range = {0, 1000})
    public float altitudeScale = 1;

    @Persisted
    private ESComponentRef holder = new ESComponentRef();

    private transient ESObject cachedRoot;
    private transient int cachedEpoch;
    private transient RigidBodyComponent cachedHolder;
    private transient LevelPhysicsScene scene;
    private transient float angleOfAttack;
    private transient float lift;
    private transient float drag;
    private transient float density;

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    @OnlyIn(Dist.CLIENT)
    public void buildConfigurator(ConfiguratorGroup group) {
        var picker = InspectorFields.componentRef("es_areo_sim.holder", List.of(RigidBodyComponent.class),
                () -> holder, picked -> setHolder((RigidBodyComponent) picked),
                () -> owner() == null ? null : owner().root());
        picker.setTips("es_areo_sim.holder.tips");
        group.addConfigurator(picker);
        super.buildConfigurator(group);
        group.addConfigurator(new AerodynamicEnvelopeConfigurator(this));
    }

    public void setHolder(@Nullable RigidBodyComponent rigid) {
        holder = new ESComponentRef(rigid);
        clearHolderCache();
    }

    private void clearHolderCache() {
        cachedRoot = null;
        cachedHolder = null;
    }

    @Nullable
    public RigidBodyComponent resolveHolder() {
        var instance = tree();
        if (instance == null) return null;
        ESObject root = instance.root();
        int epoch = root.structureEpoch();
        if (root == cachedRoot && epoch == cachedEpoch) return cachedHolder;
        cachedRoot = root;
        cachedEpoch = epoch;
        cachedHolder = null;
        if (holder.isSet()) {
            if (holder.resolve(root) instanceof RigidBodyComponent rigid) cachedHolder = rigid;
        } else {
            for (ESObject object = owner(); object != null; object = object.parent()) {
                cachedHolder = object.getComponent(RigidBodyComponent.class);
                if (cachedHolder != null) break;
            }
        }
        return cachedHolder;
    }

    @Override
    public void onLoaded() {
        clearHolderCache();
    }

    @ScriptCallable
    public void setDeflection(float degrees) {
        if (Float.isFinite(degrees)) deflection = Math.clamp(degrees, -45f, 45f);
    }

    @ScriptCallable(pure = true)
    public float getDeflection() { return deflection; }

    @ScriptCallable(pure = true)
    public float getAngleOfAttack() { return angleOfAttack; }

    @ScriptCallable(pure = true)
    public float getLift() { return lift; }

    @ScriptCallable(pure = true)
    public float getDrag() { return drag; }

    @ScriptCallable(pure = true)
    public float getAirDensity() { return density; }

    @Override
    public void updateTick(float deltaSeconds) {
        Level level = level();
        var holder = resolveHolder();
        var flight = holder == null ? null : holder.owner().getComponent(FlightComponent.class);
        LevelPhysicsScene next = level == null || level.isClientSide() || !isActive() || (flight != null && flight.isActive())
                ? null : LevelPhysicsScene.of(level);
        if (next == scene) return;
        detachScene();
        scene = next;
        if (scene != null) scene.add(this);
    }

    private void detachScene() {
        if (scene != null) scene.remove(this);
        sceneClosed();
    }

    @Override
    public void onDisable() { detachScene(); }

    @Override
    public void onDetach() { detachScene(); }

    @Override
    public void sceneClosed() {
        scene = null;
        clearHolderCache();
        angleOfAttack = lift = drag = density = 0;
    }

    @Override
    public void afterTick() {}

    @Override
    public void beforeTick(float tickSeconds) {
        angleOfAttack = lift = drag = density = 0;
        if (scene == null || !isActive() || !isTickEnabled() || level() == null) return;
        RigidBodyComponent rigid = resolveHolder();
        if (rigid == null || !rigid.isActive()) return;
        Body body = rigid.currentBody();
        if (body != null && body.isValid() && body.world() == scene.world()
                && body.isEnabled() && body.type() == BodyType.DYNAMIC) {
            applySurface(rigid.owner(), body);
        }
    }

    public static float airDensity(double altitude) {
        double height = Math.max(0, altitude);
        double ratio = 1 - 0.0065 * Math.min(height, 11000) / 288.15;
        return (float) (1.225 * Math.pow(ratio, 4.25588) * Math.exp(-Math.max(0, height - 11000) / 6341.62));
    }

    void applySurface(ESObject root, Body body) {
        var sample = sampleSurface(root, body);
        if (sample == null) return;
        density = sample.density;
        angleOfAttack = sample.angle;
        lift = sample.loads.lift();
        drag = sample.loads.drag();
        var point = sample.point;
        var force = sample.direction.cross(sample.axis, new Vector3f()).mul(lift).fma(-drag, sample.direction);
        if (force.isFinite()) body.applyForce(force.x, force.y, force.z, point.x, point.y, point.z);
    }

    record SurfaceSample(Vector3d point, Vector3f offset, Vector3f direction, Vector3f axis,
                         float density, float angle, Loads loads) {}

    @Nullable
    SurfaceSample sampleSurface(ESObject root, Body body) {
        if (!(span > 0 && chord > 0)) return null;
        Vector3d origin = body.position(new Vector3d());
        float density = airDensity((origin.y - level().getSeaLevel()) * altitudeScale);
        Matrix4f base = root.levelMatrix(new Matrix4f(), 1f, origin.x, origin.y, origin.z);
        Matrix4f surface = owner().levelMatrix(new Matrix4f(), 1f, origin.x, origin.y, origin.z);
        Quaternionf correction = body.rotation(new Quaternionf()).mul(Rotations.of(base, new Quaternionf()).invert());
        Vector3f offset = surface.getTranslation(new Vector3f()).sub(base.getTranslation(new Vector3f())).rotate(correction);
        Vector3d point = origin.add(offset.x, offset.y, offset.z);
        Quaternionf basis = correction.mul(Rotations.of(surface, new Quaternionf()))
                .rotateX((float) -Math.toRadians(incidence + deflection));
        Vector3f axis = basis.transformUnitPositiveX(new Vector3f());
        Vector3f up = basis.transformUnitPositiveY(new Vector3f());
        Vector3f forward = basis.transformUnitPositiveZ(new Vector3f());
        Vector3f velocity = body.pointVelocity(point.x, point.y, point.z, new Vector3f());
        velocity.fma(-velocity.dot(axis), axis);
        float speed = velocity.length();
        if (!(speed > 0.01f) || !Float.isFinite(speed)) return null;

        double alpha = Math.atan2(-velocity.dot(up), velocity.dot(forward));
        double pitchRate = -body.angularVelocity(new Vector3f()).dot(axis);
        Loads loads = sampleLoads(alpha, speed, pitchRate, density, surface.getScale(new Vector3f()));
        return new SurfaceSample(point, offset, velocity.div(speed), axis, density, (float) Math.toDegrees(alpha), loads);
    }

    public record Loads(float lift, float drag) {}

    public Loads sampleLoads(double alpha, float speed, double pitchRate, float airDensity) {
        return sampleLoads(alpha, speed, pitchRate, airDensity, surfaceScale());
    }

    public Vector3f surfaceScale() {
        return owner() == null ? new Vector3f(1) : owner().transform().localToWorld().getScale(new Vector3f());
    }

    private Loads sampleLoads(double alpha, float speed, double pitchRate, float airDensity, Vector3f scale) {
        float span = this.span * scale.x;
        float chord = this.chord * scale.z;
        if (!(span > 0 && chord > 0)) return new Loads(0, 0);
        double aspect = span / chord;
        double blend = 1 / (1 + Math.exp((Math.abs(alpha) - Math.toRadians(stallAngle)) * 32));
        double slope = 2 * Math.PI * aspect / (aspect + 2);
        double liftCoefficient = liftGain * (blend * slope * alpha + (1 - blend) * 0.95 * Math.sin(2 * alpha)
                - damping * pitchRate * chord / Math.max(speed, 1));
        double sine = Math.sin(alpha);
        double dragCoefficient = baseDrag + liftCoefficient * liftCoefficient / (Math.PI * aspect) + 1.7 * sine * sine;
        double pressureArea = 0.5 * airDensity * speed * speed * span * chord;
        return new Loads((float) (pressureArea * liftCoefficient), (float) (pressureArea * dragCoefficient));
    }
}
