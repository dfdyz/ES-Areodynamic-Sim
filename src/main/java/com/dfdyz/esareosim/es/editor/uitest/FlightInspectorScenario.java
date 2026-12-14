package com.dfdyz.esareosim.es.editor.uitest;

import com.dfdyz.esareosim.es.component.FlightComponent;
import com.dfdyz.esareosim.es.component.FlightInputComponent;
import com.dfdyz.esareosim.es.component.FlightRig;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.entitystudio.gui.editor.prefab.ESObjectInspector;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.prefab.*;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.editor.ui.EditorWindow;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.*;
import net.minecraft.nbt.CompoundTag;

@LDLRegisterClient(name = "es_flight_inspector", group = "es_areo_sim", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public final class FlightInspectorScenario implements UIScenario {
    @Override
    public void configure(ScenarioOptions options) {
        options.guiScale(2).scenarioTimeoutMs(60000);
    }

    private static boolean has(ConfiguratorGroup group, String name) {
        if (group == null) return false;
        for (var row : group.getConfigurators()) {
            if (row.getSourceField() != null && name.equals(row.getSourceField().getName())) return true;
            if (row instanceof ConfiguratorGroup nested && has(nested, name)) return true;
        }
        return false;
    }

    @Override
    public void define(ScenarioBuilder scenario) {
        scenario.step("save preferences", context -> context.put("prefs", EditorPrefs.snapshot()));
        scenario.teardown("restore preferences", context -> {
            if (context.get("prefs") instanceof CompoundTag saved) EditorPrefs.restore(saved);
        });
        scenario.openModularUI("ES flight inspector", context -> new ModularUI(
                UI.of(EditorWindow.open(ESEditor.WINDOW_ID, ESEditor::new).setId("es_editor"))))
                .awaitModularUI().waitUntil("editor", context -> ESEditor.current() != null && ESEditor.current().getSizeWidth() > 0)
                .step("new document", context -> ESEditor.current().loadProject(new ESPrefabProject(), null))
                .waitUntil("open", context -> ESEditor.current().prefabRoot() != null)
                .step("load shipped aircraft", context -> {
                    var template = new PrefabLoader.Cache().template(FlightComponent.ID);
                    var root = ESObject.deserialize(template.serialize());
                    var flight = root.getComponent(FlightComponent.class);
                    flight.slewRate = 39;
                    flight.wheelSensitivity = 7;
                    var copy = ESObject.deserialize(root.serialize()).getComponent(FlightComponent.class);
                    context.check("saved inspector limits", copy.slewRate == 39 && copy.wheelSensitivity == 7);
                    ESEditor.current().prefabRoot().addChild(root);
                    context.put("plane", root);
                    for (var component : root.components()) ESObjectInspector.unfold(component);
                    ESEditor.current().prefabSession().select(root);
                }).frames(6).step("native inspector fields", context -> {
                    var shown = ESEditor.current().inspectorView.inspector.getInspectedConfigurable();
                    context.require("object inspector", shown instanceof ESObjectInspector);
                    var inspector = (ESObjectInspector) shown;
                    ESObject root = context.get("plane");
                    var flight = inspector.groupOf(root.getComponent(FlightComponent.class));
                    var input = inspector.groupOf(root.getComponent(FlightInputComponent.class));
                    var rig = inspector.groupOf(root.getComponent(FlightRig.class));
                    context.check("context asset", has(inspector.groupOf(root.getComponent(InputContextComponent.class)), "context"));
                    for (String key : new String[]{"pilot", "bodyRef", "leftRef", "lead", "boundary", "slewRate", "wheelSensitivity", "loadLimit", "alphaLimit"}) {
                        context.check("controller: " + key, has(flight, key));
                    }
                    for (String key : new String[]{"pitch", "yaw", "roll", "throttle", "horizontal", "vertical", "brake", "gear", "canopy"}) {
                        context.check("action: " + key, has(input, key));
                    }
                    for (String key : new String[]{"source", "controller", "leftInner", "rudder", "nozzle", "canopy"}) {
                        context.check("rig: " + key, has(rig, key));
                    }
                }).screenshot("aircraft_inspector").closeScreen();
    }
}
