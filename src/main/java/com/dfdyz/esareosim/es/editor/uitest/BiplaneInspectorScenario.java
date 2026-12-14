package com.dfdyz.esareosim.es.editor.uitest;

import com.dfdyz.esareosim.es.editor.widget.AerodynamicSurfaceGizmo;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.entitystudio.gui.editor.prefab.ColliderGizmo;
import com.lowdragmc.entitystudio.gui.editor.prefab.ComponentGizmos;
import com.lowdragmc.entitystudio.gui.editor.prefab.ESObjectInspector;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.editor.ui.EditorWindow;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.capture.FrameCapture;
import net.minecraft.nbt.CompoundTag;

@LDLRegisterClient(name = "es_aero_inspector", group = "es_areo_sim", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public final class BiplaneInspectorScenario implements UIScenario {
    private static final String KIND = AerodynamicSurfaceGizmo.KIND;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("es_areo_sim", "editor", "gizmo").guiScale(2).scenarioTimeoutMs(90000);
    }

    @Override
    public void define(ScenarioBuilder scenario) {
        scenario.step("save editor preferences", context -> context.put("prefs", EditorPrefs.snapshot()));
        scenario.teardown("restore editor preferences", context -> {
            if (context.get("prefs") instanceof CompoundTag saved) EditorPrefs.restore(saved);
        });
        scenario.openModularUI("EntityStudio prefab editor", context -> new ModularUI(
                        UI.of(EditorWindow.open(ESEditor.WINDOW_ID, ESEditor::new).setId("es_editor"))))
                .awaitModularUI().waitUntil("editor ready", context -> ESEditor.current() != null && ESEditor.current().getSizeWidth() > 0)
                .step("empty project", context -> ESEditor.current().loadProject(new ESPrefabProject(), null))
                .waitUntil("prefab open", context -> ESEditor.current().prefabRoot() != null)
                .step("select upper left wing on the biplane", context -> {
                    var scene = ESEditor.current().prefabSession().sceneView;
                    scene.getViewContainer().selectView(scene);
                    var plane = ESObject.deserialize(BiplaneFixture.create().serialize());
                    plane.transform().localPosition(0, 1, 0);
                    ESEditor.current().prefabRoot().addChild(plane);
                    context.put("plane", plane);
                    var wing = BiplaneFixture.wing(plane, 0);
                    ESObjectInspector.unfold(wing);
                    ComponentGizmos.setShown(ColliderGizmo.KIND, true);
                    ComponentGizmos.setShowAll(ColliderGizmo.KIND, true);
                    ComponentGizmos.setShown(KIND, false);
                    ComponentGizmos.setShowAll(KIND, false);
                    ESEditor.current().prefabSession().select(wing.owner());
                }).awaitElement("#es_aero_preview").frames(6)
                .checkExists("#es_aero_speed")
                .check("wing dimensions survive prefab round trip", context -> {
                    var wing = BiplaneFixture.wing(context.get("plane"), 0);
                    return wing.span == 1.6f && wing.chord == 0.62f && wing.incidence == 6;
                })
                .step("measure viewport without aerodynamic overlays", context -> {
                    context.put("baseline", pixels(255, 101, 188));
                    ComponentGizmos.setShown(KIND, true);
                }).frames(5)
                .check("selected wing outline drawn", context -> pixels(255, 101, 188) > context.<Integer>get("baseline") + 25)
                .step("show all six panels", context -> {
                    context.put("single", pixels(66, 220, 220));
                    ComponentGizmos.setShowAll(KIND, true);
                }).frames(5)
                .check("other panels appear in show-all mode", context -> pixels(66, 220, 220) > context.<Integer>get("single") + 80)
                .screenshot("biplane")
                .step("shorten and deflect the selected panel", context -> {
                    context.put("full", pixels(255, 101, 188));
                    var wing = BiplaneFixture.wing(context.get("plane"), 0);
                    wing.span = 0.4f;
                    wing.setDeflection(25);
                }).frames(5)
                .check("shortened panel has a smaller outline", context -> {
                    int count = pixels(255, 101, 188);
                    return count > context.<Integer>get("baseline") && count < context.<Integer>get("full");
                }).screenshot("shortened").closeScreen();
    }

    private static int pixels(int red, int green, int blue) {
        var bounds = ElementBounds.of(ESEditor.current().prefabSession().sceneView);
        int count = 0;
        try (var frame = FrameCapture.grab(); var image = FrameCapture.crop(frame, bounds, 0)) {
            if (image == null) return 0;
            for (int row = 0; row < image.getHeight(); row++) {
                for (int column = 0; column < image.getWidth(); column++) {
                    int value = image.getPixelRGBA(column, row);
                    if (Math.abs((value & 255) - red) <= 20 && Math.abs((value >> 8 & 255) - green) <= 20
                            && Math.abs((value >> 16 & 255) - blue) <= 20) count++;
                }
            }
        }
        return count;
    }
}
