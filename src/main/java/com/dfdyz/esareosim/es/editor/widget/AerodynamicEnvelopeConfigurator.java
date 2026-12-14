package com.dfdyz.esareosim.es.editor.widget;

import com.dfdyz.esareosim.es.component.AerodynamicSurfaceComponent;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Slider;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import java.util.Locale;
import net.minecraft.network.chat.Component;

public final class AerodynamicEnvelopeConfigurator extends Configurator {
    private final AerodynamicSurfaceComponent surface;
    private static final float SOUND_SPEED = 340.294f;
    private static final float MAX_SPEED = 3 * SOUND_SPEED;
    private float speed = 70;
    private final SpeedControl inlineSpeed = new SpeedControl("es_aero_speed");
    private SpeedControl windowSpeed;
    private Dialog window;

    private final class SpeedControl extends UIElement {
        private final Slider slider = new Slider.Horizontal();
        private final Label label = new Label();

        SpeedControl(String id) {
            layout(layout -> layout.widthPercent(100));
            slider.setId(id);
            slider.layout(layout -> layout.widthPercent(96).marginLeftPercent(2));
            slider.setRange(1, MAX_SPEED).sliderStyle(style -> style.sliderStep(1f / (MAX_SPEED - 1)));
            refresh();
            slider.setOnValueChanged(value -> {
                speed = Math.min(MAX_SPEED, Math.round(value));
                inlineSpeed.refresh();
                if (windowSpeed != null) windowSpeed.refresh();
            });
            addChildren(label, slider);
        }

        void refresh() {
            slider.setValue(speed, false);
            label.setText(Component.translatable("es_areo_sim.envelope.speed",
                    Math.round(speed), String.format(Locale.ROOT, "%.2f", speed / SOUND_SPEED)));
        }
    }

    public AerodynamicEnvelopeConfigurator(AerodynamicSurfaceComponent surface) {
        super("es_areo_sim.envelope");
        this.surface = surface;
        var preview = new AerodynamicEnvelopePlot(surface, false, () -> speed);
        preview.setId("es_aero_preview");
        preview.layout(layout -> layout.widthPercent(100).aspectRatio(2f));
        preview.addEventListener(UIEvents.DOUBLE_CLICK, event -> {
            if (event.button != 0) return;
            event.stopPropagation();
            openWindow(event.x, event.y);
        });
        addChildren(preview, inlineSpeed);
        addEventListener(UIEvents.REMOVED, event -> {
            if (window != null) window.close();
        });
    }

    private void openWindow(float x, float y) {
        var ui = getModularUI();
        if (ui == null) return;
        if (window != null) window.close();
        var plot = new AerodynamicEnvelopePlot(surface, true, () -> speed);
        plot.setId("es_aero_plot");
        plot.layout(layout -> layout.widthPercent(100).flex(1));
        var dialog = new Dialog();
        dialog.setTitle(Component.translatable("es_areo_sim.envelope.window").getString());
        dialog.allowInteraction();
        dialog.windowMode(x, y, 480, 300);
        dialog.setClickOutsideClose(false);
        var spacer = new UIElement();
        spacer.layout(layout -> layout.flex(1));
        var close = new Button();
        close.setId("es_aero_close");
        close.noText().addPreIcon(Icons.WINDOW_CLOSE);
        close.addClass("__white_icon__");
        close.layout(layout -> layout.heightPercent(80).aspectRatio(1f));
        close.setOnClick(event -> dialog.close());
        dialog.titleBar.addChildren(spacer, close);
        dialog.addContent(plot);
        windowSpeed = new SpeedControl("es_aero_window_speed");
        dialog.addContent(windowSpeed);
        dialog.setOnClose(() -> {
            window = null;
            windowSpeed = null;
        });
        window = dialog;
        dialog.show(ui);
    }
}
