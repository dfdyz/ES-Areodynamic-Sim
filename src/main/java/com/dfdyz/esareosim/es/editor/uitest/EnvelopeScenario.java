package com.dfdyz.esareosim.es.editor.uitest;

import com.dfdyz.esareosim.es.component.AerodynamicSurfaceComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Slider;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;

@LDLRegisterClient(name = "es_aero_envelope", group = "es_areo_sim", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public final class EnvelopeScenario implements UIScenario {
    private static final String INLINE = "#es_aero_speed";
    private static final String WINDOW = "#es_aero_window_speed";
    private static final String PLOT = "#es_aero_plot";
    private static final String PREVIEW = "#es_aero_preview";

    @Override
    public void configure(ScenarioOptions options) {
        options.requiresWorld(false).guiScale(2).tags("es_areo_sim", "editor").defaultSettleMs(50);
    }

    @Override
    public void define(ScenarioBuilder scenario) {
        var surface = new AerodynamicSurfaceComponent();
        surface.setDeflection(7);
        scenario.openModularUI("aerodynamic surface inspector", context -> {
            var root = new UIElement();
            root.layout(layout -> layout.widthPercent(100).heightPercent(100));
            var group = new ConfiguratorGroup("Surface", false);
            group.layout(layout -> layout.widthPercent(26));
            surface.buildConfigurator(group);
            root.addChild(group);
            return new ModularUI(UI.of(root), context.player());
        }).awaitModularUI().awaitElement(INLINE).frames(4)
                .checkVisible(PREVIEW)
                .checkValue(INLINE, 70f)
                .check("static lift and drag scale with speed squared", context -> {
                    var low = surface.sampleLoads(0.1, 70, 0, 1.225f);
                    var high = surface.sampleLoads(0.1, 140, 0, 1.225f);
                    return low.lift() > 0 && low.drag() > 0 && high.lift() == 4 * low.lift() && high.drag() == 4 * low.drag();
                })
                .check("root scaling changes aerodynamic area once", context -> {
                    var aircraft = new ESObject("Aircraft");
                    var wing = new ESObject("Wing");
                    aircraft.addChild(wing);
                    var panel = wing.addComponent(new AerodynamicSurfaceComponent());
                    var original = panel.sampleLoads(0.1, 70, 0, 1.225f);
                    aircraft.transform().localScale(2, 2, 2);
                    var enlarged = panel.sampleLoads(0.1, 70, 0, 1.225f);
                    return enlarged.lift() == 4 * original.lift() && enlarged.drag() == 4 * original.drag();
                })
                .screenshot("inspector")
                .click(INLINE).frames(3)
                .check("track changes thumbnail sample speed", context -> speed(context, INLINE) > 450
                        && field(context, PREVIEW, "sampledSpeed") == speed(context, INLINE))
                .doubleClick(PREVIEW).awaitElement(WINDOW).frames(4)
                .check("window inherits speed", context -> speed(context, WINDOW) == speed(context, INLINE))
                .scroll(PLOT, 2).frames(2)
                .check("wheel zooms", context -> field(context, PLOT, "zoom") > 1)
                .step("right drag plot", context -> {
                    var center = context.el(PLOT).bounds().center();
                    var input = context.input();
                    input.moveTo(center.x, center.y);
                    input.mouseDown(center.x, center.y, 1);
                    input.dragTo(center.x + 30, center.y + 20, 1);
                    input.mouseUp(center.x + 30, center.y + 20, 1);
                }).frames(2)
                .check("right drag pans both axes", context -> field(context, PLOT, "centerAngle") < 0
                        && field(context, PLOT, "centerForce") > 0)
                .drag("window speed handle to maximum", context -> context.el(WINDOW).as(Slider.class).handle,
                        context -> {
                            var track = context.el(WINDOW).bounds();
                            return new float[]{track.x() + track.width(), track.center().y};
                        }).frames(4)
                .check("Mach 3 in both controls and plots", context -> {
                    float maximum = 3 * 340.294f;
                    return speed(context, WINDOW) == maximum && speed(context, INLINE) == maximum
                            && field(context, PREVIEW, "sampledSpeed") == maximum
                            && field(context, PLOT, "sampledSpeed") == maximum;
                })
                .check("speed preserves zoom", context -> field(context, PLOT, "zoom") > 1)
                .doubleClick(PLOT).frames(3)
                .check("double click fits plot", context -> field(context, PLOT, "zoom") == 1
                        && field(context, PLOT, "centerAngle") == 0 && field(context, PLOT, "centerForce") == 0)
                .screenshot("mach3")
                .drag("window speed handle to minimum", context -> context.el(WINDOW).as(Slider.class).handle,
                        context -> {
                            var track = context.el(WINDOW).bounds();
                            return new float[]{track.x(), track.center().y};
                        }).frames(3)
                .checkValue(WINDOW, 1f).checkValue(INLINE, 1f)
                .clickAt("close plot", context -> {
                    var center = context.el("#es_aero_close").bounds().center();
                    return new float[]{center.x, center.y};
                }, 0).frames(2).checkNotExists(WINDOW)
                .doubleClick(PREVIEW).awaitElement(WINDOW).frames(3).checkValue(WINDOW, 1f)
                .check("preview leaves simulation untouched", context -> surface.getDeflection() == 7
                        && surface.getLift() == 0 && surface.getDrag() == 0)
                .closeScreen();
    }

    private static float speed(TestContext context, String selector) {
        return context.el(selector).as(Slider.class).getValue();
    }

    private static float field(TestContext context, String selector, String name) {
        return context.getField(context.el(selector).element(), name);
    }
}
