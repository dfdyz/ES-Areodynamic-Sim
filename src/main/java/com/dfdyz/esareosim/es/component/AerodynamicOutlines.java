package com.dfdyz.esareosim.es.component;

import com.dfdyz.esareosim.ESAerodynamicsSim;
import com.lowdragmc.entitystudio.client.prefab.RenderBounds;
import com.lowdragmc.entitystudio.client.render.ESRenderTypes;
import com.lowdragmc.entitystudio.client.runtime.ESAnimParallel;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

@EventBusSubscriber(modid = ESAerodynamicsSim.MODID, value = Dist.CLIENT)
public final class AerodynamicOutlines {
    private static final int MASS = 0xff00eaff;
    private static final int DRAG = 0xffff7900;

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        var client = Minecraft.getInstance();
        if (client.level == null || !client.getEntityRenderDispatcher().shouldRenderHitBoxes()) return;
        ESAnimParallel.await();
        var camera = event.getCamera().getPosition();
        var pose = event.getPoseStack().last().pose();
        var buffers = client.renderBuffers().bufferSource();
        var type = ESRenderTypes.levelXrayLines();
        float partial = FrameTime.partialTicks();
        var surfaces = new ArrayList<AerodynamicSurfaceComponent>();
        var groups = new IdentityHashMap<RigidBodyComponent, ArrayList<AerodynamicSurfaceComponent>>();
        for (var runtime : ESLevelRuntime.tracked(client.level)) {
            var host = runtime.entity();
            if (host == null || !host.isAlive()) continue;
            surfaces.clear();
            groups.clear();
            for (var tree : runtime.all()) tree.root().getComponentsInChildren(AerodynamicSurfaceComponent.class, surfaces);
            for (var surface : surfaces) {
                if (!surface.isActive() || !surface.isTickEnabled()) continue;
                var holder = surface.resolveHolder();
                if (holder != null && holder.isActive()) groups.computeIfAbsent(holder, key -> new ArrayList<>()).add(surface);
            }
            if (groups.isEmpty()) continue;
            var bounds = RenderBounds.cullingBox(host);
            double extent = Math.max(bounds.getXsize(), Math.max(bounds.getYsize(), bounds.getZsize()));
            for (var group : groups.entrySet()) {
                var holder = group.getKey();
                var body = holder.currentBody();
                if (body == null || !body.isValid()) continue;
                float radius = (float) (0.5 * extent);
                if (!(radius > 0) || !Float.isFinite(radius)) {
                    var box = body.bounds(new float[6]);
                    radius = 0.5f * Math.max(box[3] - box[0], Math.max(box[4] - box[1], box[5] - box[2]));
                }
                var origin = body.renderPosition(partial, new Vector3d()).sub(camera.x, camera.y, camera.z);
                var rotation = body.renderRotation(partial, new Quaternionf()).mul(body.rotation(new Quaternionf()).invert());
                var mass = body.worldCenter(new Vector3d()).sub(body.position(new Vector3d()));
                var lines = buffers.getBuffer(type);
                cross(lines, pose, origin, rotation.transform(mass.get(new Vector3f())), radius, MASS);
                var weighted = new Vector3f();
                float total = 0;
                for (var surface : group.getValue()) {
                    var sample = surface.sampleSurface(holder.owner(), body);
                    if (sample == null) continue;
                    float drag = sample.loads().drag();
                    if (!(drag > 0) || !Float.isFinite(drag)) continue;
                    weighted.fma(drag, sample.offset());
                    total += drag;
                }
                if (total > 0) cross(lines, pose, origin, rotation.transform(weighted.div(total)), radius, DRAG);
            }
        }
        buffers.endBatch(type);
    }

    private static void cross(VertexConsumer lines, Matrix4f pose, Vector3d origin, Vector3f offset, float radius, int color) {
        var center = origin.get(new Vector3f()).add(offset);
        if (!center.isFinite() || !(radius > 0) || !Float.isFinite(radius)) return;
        for (int axis = 0; axis < 3; axis++) {
            var normal = new Vector3f().setComponent(axis, 1);
            var start = new Vector3f(center).fma(-radius, normal);
            var end = new Vector3f(center).fma(radius, normal);
            lines.addVertex(pose, start.x, start.y, start.z).setColor(color).setNormal(normal.x, normal.y, normal.z);
            lines.addVertex(pose, end.x, end.y, end.z).setColor(color).setNormal(normal.x, normal.y, normal.z);
        }
    }
}
