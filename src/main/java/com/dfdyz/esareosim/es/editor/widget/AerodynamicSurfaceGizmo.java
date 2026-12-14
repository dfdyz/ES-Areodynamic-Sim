package com.dfdyz.esareosim.es.editor.widget;

import com.dfdyz.esareosim.ESAerodynamicsSim;
import com.dfdyz.esareosim.es.component.AerodynamicSurfaceComponent;
import com.lowdragmc.entitystudio.gui.editor.prefab.ComponentGizmos;
import com.lowdragmc.entitystudio.gui.editor.prefab.GizmoContext;
import com.lowdragmc.entitystudio.gui.editor.prefab.IComponentGizmo;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.client.utils.RenderBufferUtils;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

@EventBusSubscriber(modid = ESAerodynamicsSim.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class AerodynamicSurfaceGizmo implements IComponentGizmo<AerodynamicSurfaceComponent> {
    public static final String KIND = "es_areo_sim.aerodynamic_surface";

    @SubscribeEvent
    public static void register(FMLClientSetupEvent event) {
        event.enqueueWork(() -> ComponentGizmos.register(ESComponents.of(AerodynamicSurfaceComponent.TYPE),
                KIND, new AerodynamicSurfaceGizmo()));
    }

    @Override
    public void draw(AerodynamicSurfaceComponent surface, ESObject owner, GizmoContext context) {
        var scale = owner.transform().localToWorld().getScale(new Vector3f());
        if (!scale.isFinite() || Math.min(scale.x, Math.min(scale.y, scale.z)) < 1e-6f) return;
        var matrix = new Matrix4f(context.poseStack().last().pose())
                .scale(1 / scale.x, 1 / scale.y, 1 / scale.z)
                .rotateX((float) -Math.toRadians(surface.incidence + surface.getDeflection()));
        float halfSpan = surface.span / 2;
        float halfChord = surface.chord / 2;
        int color = context.selected() ? 0xFFFF65BC : 0xFF42DCDC;
        var lines = context.lines();
        for (int side = -1; side <= 1; side += 2) {
            line(matrix, lines, side * halfSpan, -halfChord, side * halfSpan, halfChord, color);
            line(matrix, lines, -halfSpan, side * halfChord, halfSpan, side * halfChord, color);
            line(matrix, lines, 0, halfChord * 0.8f, side * Math.min(halfSpan, halfChord) * 0.25f, halfChord * 0.45f, color);
        }
        line(matrix, lines, 0, -halfChord * 0.6f, 0, halfChord * 0.8f, color);
    }

    private static void line(Matrix4f matrix, VertexConsumer lines, float fromX, float fromZ, float toX, float toZ, int color) {
        float red = (color >> 16 & 255) / 255f;
        float green = (color >> 8 & 255) / 255f;
        float blue = (color & 255) / 255f;
        RenderBufferUtils.drawLine(matrix, lines, fromX, 0, fromZ, toX, 0, toZ, red, green, blue, 1, red, green, blue, 1);
    }
}
