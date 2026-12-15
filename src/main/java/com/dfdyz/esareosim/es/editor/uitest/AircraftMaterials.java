package com.dfdyz.esareosim.es.editor.uitest;

import com.dfdyz.esareosim.es.component.FlightComponent;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import com.lowdragmc.entitystudio.runtime.asset.AssetFolders;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;

@LDLRegisterClient(name = "aircraft_materials", group = "aircraft_authoring", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public final class AircraftMaterials implements UIScenario {
    private static final String CACHE = "es_areo_sim/es/cache/" + FlightComponent.SOURCE + "/";
    private static final String FOLDER = "es_areo_sim/materials/j10c/";
    private static final String[] NAMES = {"airframe", "canopy", "metal"};

    static String reference(int slot) {
        return AssetFile.refFor(AssetFolders.fileAt(FOLDER + NAMES[slot] + ".es_material.nbt"));
    }

    @Override
    public void configure(ScenarioOptions options) { options.requiresWorld(true); }

    @Override
    public void define(ScenarioBuilder scenario) {
        scenario.step("Author editable ES LabPBR materials", context -> {
            var resource = MaterialResource.INSTANCE;
            String[] sources = {"J-10C", "透明玻璃", "断口金属"};
            for (int slot = 0; slot < sources.length; slot++) {
                String name = NAMES[slot];
                var source = AssetFolders.fileAt(CACHE + "material/" + sources[slot] + ".es_material.nbt");
                var original = (MaterialData) resource.deserializeResource(AssetFile.read(source, resource.getName()), RegistryAccess.EMPTY);
                var material = original.withName("J-10C " + name)
                        .withParam(BuiltinShaders.SPECULAR, texture(name, "_s", original, slot))
                        .withParam(BuiltinShaders.NORMAL, texture(name, "_n", original, slot))
                        .withParam(BuiltinShaders.TINT, slot == 1 ? MaterialValue.color(0.93f, 0.98f, 1, 0.9f) : MaterialValue.color(1, 1, 1, 1));
                var target = AssetFolders.fileAt(FOLDER + name + ".es_material.nbt");
                var data = (CompoundTag) resource.serializeResource(material, RegistryAccess.EMPTY);
                context.require("write " + name, AssetFile.write(target, resource.getName(), data));
                var saved = resource.deserializeResource(AssetFile.read(target, resource.getName()), RegistryAccess.EMPTY);
                context.check("editable ES material round trip " + name, saved instanceof MaterialData restored
                        && restored.blend() == original.blend() && restored.baseColor().equals(original.baseColor())
                        && restored.params().equals(material.params()));
            }
        });
    }

    private static MaterialValue texture(String name, String suffix, MaterialData original, int slot) {
        boolean normal = suffix.equals("_n");
        var source = original.texture(normal ? BuiltinShaders.NORMAL : BuiltinShaders.SPECULAR);
        var target = AssetFolders.fileAt(FOLDER + "textures/" + name + suffix + ".png");
        try (var input = Files.newInputStream(AssetFile.fileFor(source.ref()).toPath());
             var image = NativeImage.read(input)) {
            for (int row = 0; row < image.getHeight(); row++) {
                for (int column = 0; column < image.getWidth(); column++) {
                    int pixel = image.getPixelRGBA(column, row);
                    int red = pixel & 255;
                    int green = pixel >>> 8 & 255;
                    if (normal) {
                        float strength = slot == 1 ? 0.04f : slot == 2 ? 1.15f : 0.65f;
                        red = Math.round(128 + (red - 128) * strength);
                        green = Math.round(128 + (green - 128) * strength);
                        image.setPixelRGBA(column, row, pixel & 0xffff0000 | green << 8 | red);
                    } else {
                        int smoothness = switch (slot) {
                            case 1 -> 244;
                            case 2 -> 100 + red * 96 / 255;
                            default -> green >= 230 ? 155 : 55 + red * 76 / 255;
                        };
                        int reflectance = slot == 1 ? 10 : slot == 2 || green >= 230 ? 230 : 10;
                        image.setPixelRGBA(column, row, 0xff000000 | reflectance << 8 | smoothness);
                    }
                }
            }
            Files.createDirectories(target.toPath().getParent());
            image.writeToFile(target);
            return MaterialValue.texture(AssetFile.refFor(target));
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
