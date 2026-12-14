package com.dfdyz.esareosim.es.editor.uitest;

import com.dfdyz.esareosim.es.component.AerodynamicSurfaceComponent;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyType;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

@LDLRegisterClient(name = "es_aero_physics", group = "es_areo_sim", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public final class BiplanePhysicsScenario implements UIScenario {
    private enum Case { LEVEL, DISABLED, THIN_AIR, LEFT, RIGHT, REST }

    @Override
    public void configure(ScenarioOptions options) {
        options.requiresWorld(true).tags("es_areo_sim", "physics").settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder scenario) {
        scenario.teardownServer("destroy temporary prefabs", context -> {
            for (Case test : Case.values()) {
                PrefabInstance tree = context.get(test.name());
                if (tree != null) tree.destroy();
            }
        });
        scenario.server("place six biplanes and start their ES components", context -> {
            for (Case test : Case.values()) {
                ESObject fixture = BiplaneFixture.create();
                if (test == Case.REST) BiplaneFixture.wing(fixture, 0).setHolder(fixture.getComponent(RigidBodyComponent.class));
                ESObject root = ESObject.deserialize(fixture.serialize());
                for (int index = 0; index < 4; index++) {
                    var wing = BiplaneFixture.wing(root, index);
                    if (test == Case.THIN_AIR) wing.altitudeScale = 25;
                    if (test == Case.DISABLED) wing.setEnabled(false);
                    if (test == Case.LEFT || test == Case.RIGHT) {
                        wing.setDeflection((index % 2 == 0 ? 4 : -4) * (test == Case.LEFT ? 1 : -1));
                    }
                }
                var at = new Vec3(context.player().getX() + 6 * test.ordinal(),
                        context.level().getSeaLevel() + 200, context.player().getZ());
                var tree = PrefabInstance.placedIn(context.level(), at, new Quaternionf()).adopt(root);
                context.put(test.name(), tree);
                tree.updateTick();
                Body body = body(context, test);
                context.check(test + " has a dynamic body", body != null && body.type() == BodyType.DYNAMIC);
                if (body != null && test != Case.REST) {
                    Vector3f launch = body.rotation(new Quaternionf()).transformUnitPositiveZ(new Vector3f()).mul(30);
                    body.setLinearVelocity(launch.x, launch.y, launch.z);
                }
            }
        }).serverTicks(4).server("read actual Box3D motion and surface loads", context -> {
            for (Case test : Case.values()) {
                var body = body(context, test);
                var wing = wing(context, test);
                context.log(test + " velocity=" + body.linearVelocity(new Vector3f()) + " spin="
                        + body.angularVelocity(new Vector3f()) + " lift=" + wing.getLift() + " drag=" + wing.getDrag());
                context.check(test + " stays finite", body.linearVelocity(new Vector3f()).isFinite()
                        && body.angularVelocity(new Vector3f()).isFinite());
            }
            var level = wing(context, Case.LEVEL);
            var thin = wing(context, Case.THIN_AIR);
            var velocity = body(context, Case.LEVEL).linearVelocity(new Vector3f());
            context.check("positive AoA creates lift and drag", level.getAngleOfAttack() > 0 && level.getLift() > 0 && level.getDrag() > 0);
            context.check("airframe rises and slows", velocity.y > 0 && velocity.length() < 30);
            context.check("symmetric panels do not roll", Math.abs(roll(context, Case.LEVEL)) < 0.001);
            context.check("inactive wings do not lift", wing(context, Case.DISABLED).getLift() == 0
                    && Math.abs(body(context, Case.DISABLED).linearVelocity(new Vector3f()).y) < 0.01);
            context.check("scaled altitude samples 5 km", Math.abs(thin.getAirDensity() - 0.7361f) < 0.002f);
            context.check("thin air reduces lift and climb", thin.getLift() > 0 && thin.getLift() < level.getLift()
                    && body(context, Case.THIN_AIR).linearVelocity(new Vector3f()).y < velocity.y);
            context.check("differential incidence reverses roll", roll(context, Case.LEFT) < -0.001 && roll(context, Case.RIGHT) > 0.001);
            context.check("stationary wings generate no forces", wing(context, Case.REST).getLift() == 0
                    && wing(context, Case.REST).getDrag() == 0 && body(context, Case.REST).linearVelocity(new Vector3f()).length() < 0.001);
            level.setEnabled(false);
        }).serverTicks(2).checkServer("disabling removes the force callback", context -> wing(context, Case.LEVEL).getLift() == 0)
                .server("holder cache follows hierarchy and explicit selection", BiplanePhysicsScenario::checkHolders);
    }

    private static void checkHolders(ServerContext context) {
        ESObject root = context.<PrefabInstance>get(Case.REST.name()).root();
        var original = root.getComponent(RigidBodyComponent.class);
        var manual = wing(context, Case.REST);
        var automatic = BiplaneFixture.wing(root, 1);
        context.check("automatic holder starts at root", automatic.resolveHolder() == original);
        var branch = new ESObject("Secondary holder");
        var secondary = branch.addComponent(new RigidBodyComponent());
        root.addChild(branch);
        branch.addChild(automatic.owner());
        branch.addChild(manual.owner());
        context.check("automatic holder changes after reparent", automatic.resolveHolder() == secondary);
        context.check("serialized explicit holder survives reparent", manual.resolveHolder() == original);
        automatic.setHolder(original);
        context.check("explicit selection overrides cached parent immediately", automatic.resolveHolder() == original);
        manual.setHolder(secondary);
        branch.removeComponent(secondary);
        context.check("deleted explicit holder never falls back", manual.resolveHolder() == null && manual.resolveHolder() == null);
        manual.setHolder(null);
        context.check("clearing a missing target restores automatic resolution", manual.resolveHolder() == original);
        var replacement = branch.addComponent(new RigidBodyComponent());
        context.check("new closer holder invalidates automatic cache", manual.resolveHolder() == replacement);
        context.check("manual binding ignores closer holder", automatic.resolveHolder() == original);
    }

    private static Body body(ServerContext context, Case test) {
        return context.<PrefabInstance>get(test.name()).root().getComponent(RigidBodyComponent.class).currentBody();
    }

    private static AerodynamicSurfaceComponent wing(ServerContext context, Case test) {
        return BiplaneFixture.wing(context.<PrefabInstance>get(test.name()).root(), 0);
    }

    private static float roll(ServerContext context, Case test) {
        var body = body(context, test);
        return body.angularVelocity(new Vector3f()).dot(body.rotation(new Quaternionf()).transformUnitPositiveZ(new Vector3f()));
    }
}
