package com.dfdyz.esareosim.es.editor.uitest;

import com.dfdyz.esareosim.ESAerodynamicsSim;
import com.lowdragmc.entitystudio.gui.editor.importer.GltfImporter;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportSettings;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.*;
import java.io.File;

@LDLRegisterClient(name = "es_morph_probe", group = "aircraft_authoring", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public final class MorphProbe implements UIScenario {
    @Override
    public void define(ScenarioBuilder scenario) {
        scenario.step("Compare equivalent triangle morph targets", context -> {
            for (String name : new String[]{"dense.glb", "sparse.glb"}) {
                var result = new GltfImporter().importModel(new File("../reports/es-morph", name), ImportSettings.DEFAULT);
                ESAerodynamicsSim.LOGGER.info("Morph probe {} success={} issues={}", name, result.success(), result.issues());
                context.check(name + " imports one target", result.success() && result.meshes().getFirst().submesh(0).morphTargetCount() == 1);
            }
        });
    }
}
