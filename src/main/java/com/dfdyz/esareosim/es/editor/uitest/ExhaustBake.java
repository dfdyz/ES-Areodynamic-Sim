package com.dfdyz.esareosim.es.editor.uitest;

import com.dfdyz.esareosim.es.component.FlightRig;
import com.lowdragmc.entitystudio.runtime.asset.AssetFolders;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentAlphaBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentBaseColorBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.input.UVNode;
import com.lowdragmc.kilagraph.rendertype.nodes.input.VertexColorNode;
import com.lowdragmc.kilagraph.rendertype.nodes.channel.SplitNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.basic.MultiplyNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.basic.SubtractNode;
import com.lowdragmc.photon.client.gameobject.emitter.particle.FacingMode;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.kilagraph.rendertype.nodes.input.basic.Vec2Node;
import com.lowdragmc.kilagraph.rendertype.nodes.input.basic.Vec3Node;
import com.lowdragmc.kilagraph.rendertype.nodes.math.vector.SphereMaskNode;
import com.lowdragmc.kilagraph.test.gametest.KGGameTestHelpers;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.photon.client.fx.FX;
import com.lowdragmc.photon.client.gameobject.emitter.data.EmissionSetting;
import com.lowdragmc.photon.client.gameobject.emitter.data.MaterialSetting;
import com.lowdragmc.photon.client.gameobject.emitter.data.material.BlendMode;
import com.lowdragmc.photon.client.gameobject.emitter.data.material.kila.KilaPresets;
import com.lowdragmc.photon.client.gameobject.emitter.data.material.ShaderGraphMaterial;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunction;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunction3;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleConfig;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter;
import com.lowdragmc.photon.client.shadergraph.PhotonShaderCompiler;
import com.lowdragmc.photon.client.shadergraph.ShaderGraph;
import com.lowdragmc.photon.gui.editor.FXProject;
import com.lowdragmc.photon.gui.editor.resource.ShaderGraphResource;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.joml.Vector3f;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;

@LDLRegisterClient(name = "exhaust_bake", group = "aircraft_authoring", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public final class ExhaustBake implements UIScenario {
    @Override
    public void configure(ScenarioOptions options) { options.requiresWorld(true); }

    @Override
    public void define(ScenarioBuilder scenario) {
        scenario.step("Bake exhaust without replacing aircraft settings", context -> write());
    }

    static void write() {
        try {
            var glow = material("burner", 1f, 0.075f, 0.012f);
            var core = material("core", 1f, 0.73f, 0.36f);
            var flame = material("flame", 0.25f, 0.54f, 1f);
            var inner = material("inner", 1f, 0.48f, 0.68f);
            var inside = new FX();
            inside.getFxData().objects().add(particle("glow0", glow, -0.12f, 0.44f));
            inside.getFxData().objects().add(particle("glow1", glow, -0.01f, 0.43f));
            for (int index = 0; index < FlightRig.HEAT_LAYERS; index++) {
                var haze = KilaPresets.JET_EXHAUST.create();
                haze.screenDistortion.vectorOnly = true;
                haze.screenDistortion.keepForeground = true;
                haze.screenDistortion.texture.scroll(0.13f, 0.85f + 0.07f * index);
                inside.getFxData().objects().add(particle("heat" + index, new MaterialSetting(haze),
                        0.55f + 0.38f * index, 0.73f + 0.035f * index));
            }
            save("burner", inside);
            var plume = new FX();
            plume.getFxData().objects().add(particle("chamber0", core, -0.13f, 0.46f));
            plume.getFxData().objects().add(particle("chamber1", core, -0.02f, 0.42f));
            plume.getFxData().objects().add(particle("chamber2", core, 0.025f, 0.37f));
            var mach = material("mach", 0.52f, 0.82f, 1.35f);
            var light = material("radiance", 0.14f, 0.48f, 1.65f);
            var shock = material("shock", 0.65f, 1.15f, 1.8f);
            float length = FlightRig.plumeLength(1);
            for (int index = 0; index <= FlightRig.PLUME_SEGMENTS; index++) {
                float progress = index / (float) FlightRig.PLUME_SEGMENTS;
                float pinch = (float) Math.cos((index - 6) * Math.PI / 4);
                float radius = (0.49f - 0.055f * pinch) * (1 - 0.65f * progress);
                plume.getFxData().objects().add(particle("plume" + index, index < 4 ? inner : flame, length * progress, radius));
                if (index % 2 == 0) {
                    plume.getFxData().objects().add(particle("light" + index, light, length * progress, radius * 1.32f));
                }
            }
            for (int index = 0; index < FlightRig.MACH_RINGS; index++) {
                float progress = FlightRig.ringPosition(index);
                float radius = 0.44f * (1 - 0.65f * progress);
                plume.getFxData().objects().add(particle("mach" + index, mach, length * progress, radius));
                for (int slice = -3; slice <= 3; slice++) {
                    float width = radius * (0.31f + 0.19f * Math.abs(slice));
                    plume.getFxData().objects().add(particle("shock" + index + "_" + slice, shock,
                            length * progress + slice * 0.084f, width));
                }
            }
            save("afterburner", plume);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static FilePath material(String name, float red, float green, float blue) throws IOException {
        var graph = new ShaderGraph() {
            @Override
            protected void initializeDefaultEntityShader() {}
        };
        var uv = KGGameTestHelpers.addRegisteredNode(graph, UVNode.class);
        var center = KGGameTestHelpers.addRegisteredNode(graph, Vec2Node.class);
        KGGameTestHelpers.setInputConstant(center, "x", 0.5f);
        KGGameTestHelpers.setInputConstant(center, "y", 0.5f);
        var mask = KGGameTestHelpers.addRegisteredNode(graph, SphereMaskNode.class);
        KGGameTestHelpers.wire(graph, mask.getInputsById().get("coords"), uv.getOutputsById().get("out"));
        KGGameTestHelpers.wire(graph, mask.getInputsById().get("center"), center.getOutputsById().get("out"));
        boolean wall = name.equals("burner");
        boolean mach = name.equals("mach");
        boolean disk = wall || mach || name.equals("core");
        KGGameTestHelpers.setInputConstant(mask, "radius", disk ? 0.35f : 0.09f);
        boolean soft = name.equals("radiance") || name.equals("shock");
        KGGameTestHelpers.setInputConstant(mask, "hardness", mach ? 0.86f : soft ? 0.61f : disk ? 0.86f : 0.60f);
        var coverage = mask.getOutputsById().get("out");
        if (soft) {
            var falloff = KGGameTestHelpers.addRegisteredNode(graph, MultiplyNode.class);
            KGGameTestHelpers.wire(graph, falloff.getInputsById().get("a"), coverage);
            KGGameTestHelpers.wire(graph, falloff.getInputsById().get("b"), coverage);
            coverage = falloff.getOutputsById().get("out");
        }
        if (wall || mach) {
            var hole = KGGameTestHelpers.addRegisteredNode(graph, SphereMaskNode.class);
            KGGameTestHelpers.wire(graph, hole.getInputsById().get("coords"), uv.getOutputsById().get("out"));
            KGGameTestHelpers.wire(graph, hole.getInputsById().get("center"), center.getOutputsById().get("out"));
            KGGameTestHelpers.setInputConstant(hole, "radius", mach ? 0.15f : 0.21f);
            KGGameTestHelpers.setInputConstant(hole, "hardness", 0.83f);
            var ring = KGGameTestHelpers.addRegisteredNode(graph, SubtractNode.class);
            KGGameTestHelpers.wire(graph, ring.getInputsById().get("a"), coverage);
            KGGameTestHelpers.wire(graph, ring.getInputsById().get("b"), hole.getOutputsById().get("out"));
            coverage = ring.getOutputsById().get("out");
        }
        var tint = KGGameTestHelpers.addRegisteredNode(graph, Vec3Node.class);
        KGGameTestHelpers.setInputConstant(tint, "x", red);
        KGGameTestHelpers.setInputConstant(tint, "y", green);
        KGGameTestHelpers.setInputConstant(tint, "z", blue);
        var stage = graph.getFragmentStageModel();
        var color = KGGameTestHelpers.addBlock(graph, stage, FragmentBaseColorBlock.class);
        var alpha = KGGameTestHelpers.addBlock(graph, stage, FragmentAlphaBlock.class);
        KGGameTestHelpers.wire(graph, color.getInputsById().get("color"), tint.getOutputsById().get("out"));
        var vertex = KGGameTestHelpers.addRegisteredNode(graph, VertexColorNode.class);
        KGGameTestHelpers.setOption(vertex, "mode", VertexColorNode.MODE_COLOR);
        var channels = KGGameTestHelpers.addRegisteredNode(graph, SplitNode.class);
        KGGameTestHelpers.wire(graph, channels.getInputsById().get("in"), vertex.getOutputsById().get("out"));
        var opacity = KGGameTestHelpers.addRegisteredNode(graph, MultiplyNode.class);
        KGGameTestHelpers.wire(graph, opacity.getInputsById().get("a"), coverage);
        KGGameTestHelpers.wire(graph, opacity.getInputsById().get("b"), channels.getOutputsById().get("a"));
        KGGameTestHelpers.wire(graph, alpha.getInputsById().get("alpha"), opacity.getOutputsById().get("out"));
        new PhotonShaderCompiler(graph).compile();
        var resource = ShaderGraphResource.INSTANCE;
        var file = AssetFolders.fileAt("es_areo_sim/fx/" + name + resource.getFileExtension());
        Files.createDirectories(file.toPath().getParent());
        var tag = new CompoundTag();
        tag.put("data", resource.serializeGraph(graph));
        tag.putString("type", resource.getName());
        NbtIo.write(tag, file.toPath());
        return new FilePath(file);
    }

    private static ParticleEmitter particle(String name, FilePath path, float offset, float radius) {
        var material = new MaterialSetting(new ShaderGraphMaterial(path));
        material.setRenderStateSource(MaterialSetting.RenderStateSource.CUSTOM);
        material.setBlend((name.startsWith("plume") ? BlendMode.Preset.ALPHA : BlendMode.Preset.ADDITIVE).create());
        return particle(name, material, offset, radius);
    }

    private static ParticleEmitter particle(String name, MaterialSetting material, float offset, float radius) {
        var emitter = new ParticleEmitter();
        emitter.setName(name);
        var config = emitter.config;
        if (name.startsWith("glow") || name.startsWith("chamber") || name.startsWith("mach")) {
            config.renderer.setFacingMode(FacingMode.EMITTER_TRANSFORM_XY);
        }
        config.setSimulationSpace(ParticleConfig.Space.Local);
        config.setLooping(true);
        config.setDuration(400);
        config.setStartLifetime(NumberFunction.constant(400));
        config.setStartSpeed(NumberFunction.constant(0));
        config.setStartSize(new NumberFunction3(radius, radius, radius));
        config.setMaxParticles(1);
        config.setRingBufferMode(ParticleConfig.RingBufferMode.PauseUntilReplaced);
        config.shape.setScale(new NumberFunction3(0, 0, 0));
        config.emission.setEmissionRate(NumberFunction.constant(0));
        var burst = new EmissionSetting.Burst();
        burst.setCount(NumberFunction.constant(1));
        burst.cycles = 1;
        config.emission.getBursts().add(burst);
        config.renderer.getMaterials().clear();
        config.renderer.getMaterials().add(material);
        emitter.transform().localPosition(new Vector3f(0, 0, offset));
        return emitter;
    }

    private static void save(String name, FX effect) throws IOException {
        var tag = effect.serializeNBT(Platform.getFrozenRegistry());
        tag.putInt("version", FXProject.VERSION);
        NbtIo.writeCompressed(tag, AssetFolders.fileAt("es_areo_sim/fx/" + name + ".fx").toPath());
    }
}
