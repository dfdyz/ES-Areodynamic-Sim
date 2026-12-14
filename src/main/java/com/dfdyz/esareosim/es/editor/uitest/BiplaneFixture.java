package com.dfdyz.esareosim.es.editor.uitest;

import com.dfdyz.esareosim.es.component.AerodynamicSurfaceComponent;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;

final class BiplaneFixture {
    static final String[] WINGS = {"Upper left", "Upper right", "Lower left", "Lower right"};

    static ESObject create() {
        var plane = new ESObject("Biplane");
        var rigid = plane.addComponent(new RigidBodyComponent());
        rigid.setEnableGravity(false);
        rigid.setLinearDamping(0);
        rigid.setAngularDamping(0);
        rigid.setMassOverrideInKg(500, true);
        box(plane, 0, 0, 0, 0.13f, 0.13f, 1.35f);
        for (int index = 0; index < WINGS.length; index++) {
            float x = index % 2 == 0 ? -0.82f : 0.82f;
            float y = index < 2 ? 0.32f : -0.32f;
            box(plane, x, y, 0, 0.8f, 0.025f, 0.31f);
            var wing = panel(plane, WINGS[index], x, y, 0, 1.6f, 0.62f);
            wing.incidence = 6;
        }
        for (int side = -1; side <= 1; side += 2) {
            box(plane, side * 1.2f, 0, 0, 0.022f, 0.32f, 0.022f);
        }
        box(plane, 0, 0, -1.1f, 0.55f, 0.025f, 0.18f);
        box(plane, 0, 0.2f, -1.1f, 0.025f, 0.2f, 0.18f);
        panel(plane, "Tail", 0, 0, -1.1f, 1.1f, 0.36f);
        panel(plane, "Fin", 0, 0.2f, -1.1f, 0.4f, 0.36f)
                .owner().transform().setLocalRotationDegrees(new org.joml.Vector3f(0, 0, 90));
        return plane;
    }

    private static void box(ESObject root, float x, float y, float z, float width, float height, float depth) {
        var collider = root.addComponent(new ColliderComponent());
        collider.shape().kind = EsShape.Kind.BOX;
        collider.shape().halfExtents.set(width, height, depth);
        collider.offset().set(x, y, z);
        collider.setProfile(CollisionProfiles.PHYSICS_ACTOR);
    }

    private static AerodynamicSurfaceComponent panel(ESObject plane, String name, float x, float y, float z,
                                                       float span, float chord) {
        var child = new ESObject(name);
        child.transform().localPosition(x, y, z);
        var surface = child.addComponent(new AerodynamicSurfaceComponent());
        surface.span = span;
        surface.chord = chord;
        plane.addChild(child);
        return surface;
    }

    static AerodynamicSurfaceComponent wing(ESObject root, int index) {
        return root.findByName(WINGS[index]).getComponent(AerodynamicSurfaceComponent.class);
    }
}
