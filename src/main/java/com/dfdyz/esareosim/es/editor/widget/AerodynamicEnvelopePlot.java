package com.dfdyz.esareosim.es.editor.widget;

import com.dfdyz.esareosim.es.component.AerodynamicSurfaceComponent;
import com.lowdragmc.entitystudio.gui.editor.curve.CurveDrawing;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.util.DrawerHelper;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.DoubleSupplier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.joml.Vector2f;

final class AerodynamicEnvelopePlot extends UIElement {
    private static final int LIFT = 0xFF5CE6CC;
    private static final int DRAG = 0xFFFFB75A;
    private static final int LABEL = 0xFFB4C8D9;
    private static final float DENSITY = AerodynamicSurfaceComponent.airDensity(0);
    private final AerodynamicSurfaceComponent surface;
    private final boolean expanded;
    private final DoubleSupplier airspeed;
    private float sampledSpeed;
    private final DecimalFormat number = new DecimalFormat("0.###", DecimalFormatSymbols.getInstance(Locale.ROOT));
    private final List<Vector2f> lift = new ArrayList<>();
    private final List<Vector2f> drag = new ArrayList<>();
    private final Vector2f lastMouse = new Vector2f();
    private Parameters sampled;
    private float peak;
    private float zoom = 1;
    private float centerAngle;
    private float centerForce;
    private View drawn;

    private record Parameters(float span, float chord, float stall, float gain, float drag) {}

    private record View(float left, float top, float width, float height, float angle, float force,
                        float degreesPerPixel, float forcePerPixel) {
        float x(float degrees) { return left + width / 2 + (degrees - angle) / degreesPerPixel; }
        float y(float value) { return top + height / 2 - (value - force) / forcePerPixel; }
        float angleAt(float x) { return angle + (x - left - width / 2) * degreesPerPixel; }
        float forceAt(float y) { return force - (y - top - height / 2) * forcePerPixel; }
    }

    AerodynamicEnvelopePlot(AerodynamicSurfaceComponent surface, boolean expanded, DoubleSupplier airspeed) {
        this.surface = surface;
        this.expanded = expanded;
        this.airspeed = airspeed;
        style(style -> style.overflowVisible(false));
        if (!expanded) return;
        addEventListener(UIEvents.MOUSE_WHEEL, this::wheel);
        addEventListener(UIEvents.MOUSE_DOWN, event -> {
            if (event.button != 1) return;
            lastMouse.set(event.x, event.y);
            startDrag(this, null);
            event.stopPropagation();
        });
        addEventListener(UIEvents.DRAG_SOURCE_UPDATE, event -> {
            if (event.dragHandler == null || event.dragHandler.getDraggingObject() != this || drawn == null) return;
            centerAngle -= (event.x - lastMouse.x) * drawn.degreesPerPixel;
            centerForce += (event.y - lastMouse.y) * drawn.forcePerPixel;
            lastMouse.set(event.x, event.y);
            constrain();
            event.stopPropagation();
        });
        addEventListener(UIEvents.DOUBLE_CLICK, event -> {
            if (event.button != 0) return;
            resetView();
            event.stopPropagation();
        });
    }

    private void resetView() {
        zoom = 1;
        centerAngle = centerForce = 0;
    }

    private void constrain() {
        centerAngle = Math.clamp(centerAngle, -180f, 180f);
        centerForce = Math.clamp(centerForce, -peak * 6, peak * 6);
    }

    private void wheel(UIEvent event) {
        if (drawn == null || event.deltaY == 0) return;
        float next = Math.clamp(zoom * (float) Math.pow(1.2, event.deltaY), 0.25f, 64f);
        float fraction = 1 - zoom / next;
        centerAngle += (event.x - drawn.left - drawn.width / 2) * 90 / (drawn.width * zoom) * fraction;
        centerForce -= (event.y - drawn.top - drawn.height / 2) * 2 * peak / (drawn.height * zoom) * fraction;
        zoom = next;
        constrain();
        event.stopPropagation();
    }

    private AerodynamicSurfaceComponent.Loads sample(float degrees) {
        return surface.sampleLoads(Math.toRadians(degrees), sampledSpeed, 0, DENSITY);
    }

    private void updateRange() {
        var scale = surface.surfaceScale();
        var parameters = new Parameters(surface.span * scale.x, surface.chord * scale.z, surface.stallAngle, surface.liftGain, surface.baseDrag);
        float speed = (float) airspeed.getAsDouble();
        boolean changed = !parameters.equals(sampled);
        if (!changed && speed == sampledSpeed) return;
        sampledSpeed = speed;
        sampled = parameters;
        float previousPeak = peak;
        peak = 0.001f;
        for (int index = 0; index <= 180; index++) {
            var loads = sample(index * 0.25f);
            peak = Math.max(peak, Math.max(Math.abs(loads.lift()), loads.drag()) * 0.0011f);
        }
        peak = 5 * interval(peak / 5);
        drawn = null;
        if (changed) resetView();
        else centerForce *= peak / previousPeak;
    }

    private void updatePoints(View view) {
        if (view.equals(drawn)) return;
        drawn = view;
        float start = Math.max(-180, view.angleAt(view.left));
        float end = Math.min(180, view.angleAt(view.left + view.width));
        int count = Math.clamp((int) view.width, 100, 1200);
        if (lift.size() != count + 1) {
            lift.clear();
            drag.clear();
            for (int index = 0; index <= count; index++) {
                lift.add(new Vector2f());
                drag.add(new Vector2f());
            }
        }
        for (int index = 0; index <= count; index++) {
            float angle = start + (end - start) * index / count;
            var loads = sample(angle);
            lift.get(index).set(view.x(angle), view.y(loads.lift() / 1000));
            drag.get(index).set(view.x(angle), view.y(loads.drag() / 1000));
        }
    }

    private static float interval(float minimum) {
        double unit = Math.pow(10, Math.floor(Math.log10(minimum)));
        double ratio = minimum / unit;
        return (float) (unit * (ratio <= 1 ? 1 : ratio <= 2 ? 2 : ratio <= 5 ? 5 : 10));
    }

    private void grid(GuiGraphics graphics, View view) {
        float step = interval(view.degreesPerPixel * (expanded ? 44 : 26));
        int first = (int) Math.ceil(view.angleAt(view.left) / step);
        int last = (int) Math.floor(view.angleAt(view.left + view.width) / step);
        for (int index = first; index <= last; index++) {
            float x = view.x(index * step);
            DrawerHelper.drawSolidRect(graphics, x, view.top, 1, view.height, index == 0 ? 0xFF647990 : 0xFF293849);
            if (expanded) text(graphics, number.format(index * step) + "°", x - 6, view.top + view.height + 3, LABEL);
        }
        step = interval(view.forcePerPixel * (expanded ? 24 : 16));
        first = (int) Math.ceil(view.forceAt(view.top + view.height) / step);
        last = (int) Math.floor(view.forceAt(view.top) / step);
        for (int index = first; index <= last; index++) {
            float y = view.y(index * step);
            DrawerHelper.drawSolidRect(graphics, view.left, y, view.width, 1, index == 0 ? 0xFF647990 : 0xFF293849);
            if (expanded) text(graphics, number.format(index * step), view.left - 35, y - 3, LABEL);
        }
    }

    private static void text(GuiGraphics graphics, String value, float x, float y, int color) {
        DrawerHelper.drawText(graphics, value, x, y, 0.8f, color, false);
    }

    @Override
    public void drawBackgroundAdditional(GUIContext context) {
        super.drawBackgroundAdditional(context);
        float left = getContentX(), top = getContentY();
        float width = getContentWidth(), height = getContentHeight();
        if (width < 70 || height < 48) return;
        updateRange();
        var graphics = context.graphics;
        DrawerHelper.drawSolidRect(graphics, left, top, width, height, 0xFF101923);
        float plotWidth = width - (expanded ? 52 : 8);
        float plotHeight = height - (expanded ? 51 : 28);
        if (plotHeight < 10) return;
        var view = new View(left + (expanded ? 39 : 4), top + 15, plotWidth, plotHeight,
                centerAngle, centerForce, 90 / (zoom * plotWidth), 2 * peak / (zoom * plotHeight));
        updatePoints(view);
        grid(graphics, view);
        float angle = view.angleAt(context.mouseX);
        boolean hover = expanded && Math.abs(angle) <= 180 && context.mouseX >= view.left
                && context.mouseX <= view.left + plotWidth && context.mouseY >= view.top && context.mouseY <= view.top + plotHeight;
        context.enableScissor(view.left, view.top, plotWidth, plotHeight);
        try {
            float pixel = CurveDrawing.pixel(context);
            CurveDrawing.polyline(graphics, pixel, lift, LIFT, 1.5f);
            CurveDrawing.polyline(graphics, pixel, drag, DRAG, 1.5f);
            if (hover) DrawerHelper.drawSolidRect(graphics, context.mouseX, view.top, pixel, plotHeight, 0xCCFFFFFF);
        } finally {
            context.disableScissor();
        }
        var values = hover ? sample(angle) : null;
        String liftText = Component.translatable("es_areo_sim.envelope.lift").getString();
        String dragText = Component.translatable("es_areo_sim.envelope.drag").getString();
        text(graphics, liftText + (hover ? " " + number.format(values.lift() / 1000) : ""), left + 5, top + 4, LIFT);
        text(graphics, dragText + (hover ? " " + number.format(values.drag() / 1000) : ""), left + (expanded ? 85 : 33), top + 4, DRAG);
        text(graphics, hover ? "AoA " + number.format(angle) + "°  /  kN" : "AoA° / kN", left + (expanded ? 165 : 62), top + 4, LABEL);
        String hint = expanded ? "es_areo_sim.envelope.controls" : "es_areo_sim.envelope.open";
        text(graphics, Component.translatable(hint).getString(), left + 5, top + height - 10, LABEL);
    }
}
