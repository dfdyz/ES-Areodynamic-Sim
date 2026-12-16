package com.dfdyz.esareosim.es.component;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.SampleCursors;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.entitystudio.runtime.prefab.*;
import com.lowdragmc.entitystudio.runtime.fx.FxPlayer;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class FlightRig extends ESComponent implements PoseSourceComponent.RigLayer {
    public static final String TYPE = "es_areo_sim:flight_rig";
    @Configurable(name = "es_areo_sim.flight.controller") @ESComponentRefType(FlightComponent.class)
    private ESComponentRef controller = new ESComponentRef();
    @Configurable(name = "es_areo_sim.flight.animation") @ESComponentRefType(AnimationComponent.class)
    private ESComponentRef source = new ESComponentRef();
    @Configurable(name = "es_areo_sim.flight.canopy") @ESAssetRef(ESAssetKinds.CLIP_ID)
    private AssetRef canopy = clip("canopy.open_close");
    @Configurable(name = "es_areo_sim.flight.nozzle") @ESAssetRef(ESAssetKinds.CLIP_ID)
    private AssetRef nozzle = clip("nozzle.open_close");
    @Configurable(name = "es_areo_sim.flight.brake") @ESAssetRef(ESAssetKinds.CLIP_ID)
    private AssetRef brake = clip("airbrake.open_close");
    @Configurable(name = "es_areo_sim.flight.gear") @ESAssetRef(ESAssetKinds.CLIP_ID)
    private AssetRef gear = clip("gear.retract_deploy");
    @Configurable(name = "es_areo_sim.flight.left_inner") private BoneName leftInner = BoneName.of("左内襟翼");
    @Configurable(name = "es_areo_sim.flight.left_outer") private BoneName leftOuter = BoneName.of("左外襟翼");
    @Configurable(name = "es_areo_sim.flight.right_inner") private BoneName rightInner = BoneName.of("右内襟翼");
    @Configurable(name = "es_areo_sim.flight.right_outer") private BoneName rightOuter = BoneName.of("右外襟翼");
    @Configurable(name = "es_areo_sim.flight.fore_left") private BoneName leftFore = BoneName.of("左鸭翼");
    @Configurable(name = "es_areo_sim.flight.fore_right") private BoneName rightFore = BoneName.of("右鸭翼");
    @Configurable(name = "es_areo_sim.flight.fin") private BoneName rudder = BoneName.of("方向舵");
    private transient AnimationComponent animation;
    private transient FlightComponent flight;
    private transient int epoch;
    private final Clip[] clips = new Clip[4];
    private final ClipBinding[] bindings = new ClipBinding[4];
    private final SampleCursors[] cursors = new SampleCursors[4];
    private final float[] progress = new float[4];
    private Skeleton bound;
    private final int[] joints = new int[7];
    private final Vector3f[] axes = new Vector3f[7];
    private final float[] deflections = new float[4];
    private transient float appliedRudder;
    private transient FxPlayer burner, plume;
    private transient FxHandle lastBurner, lastPlume;
    private transient float wallAlpha, chamberAlpha, plumeAlpha, boost;

    public float appliedRudder() { return appliedRudder; }
    private final float[] previous = new float[4];
    private final float[] current = new float[4];
    private transient boolean sampled;
    private final Quaternionf turn = new Quaternionf();

    @Override
    public String type() { return TYPE; }

    private static AssetRef clip(String name) {
        return AssetRef.of("file(./ldlib2/assets/es_areo_sim/es/cache/" + FlightComponent.SOURCE + "/animation/" + name + ".es_animation.nbt)");
    }

    public void bind(FlightComponent plane, AnimationComponent player) {
        controller.set(plane);
        source.set(player);
    }

    @Override
    public void updateFrame(float seconds) {
        var root = owner().root();
        if (animation == null || root.structureEpoch() != epoch) {
            detach();
            if (!(source.resolve(root) instanceof AnimationComponent player)
                    || !(controller.resolve(root) instanceof FlightComponent plane)) return;
            epoch = root.structureEpoch();
            animation = player;
            flight = plane;
            var inside = root.findByName("burner");
            var outside = root.findByName("afterburner");
            burner = inside == null ? null : inside.getComponent(FxPlayer.class);
            plume = outside == null ? null : outside.getComponent(FxPlayer.class);
            var refs = new AssetRef[]{canopy, nozzle, brake, gear};
            for (int index = 0; index < refs.length; index++) {
                clips[index] = tree().assets().get(ESAssetKinds.CLIP, refs[index].ref());
                if (clips[index] != null) cursors[index] = new SampleCursors(clips[index]);
            }
            animation.pause();
            animation.addRigLayer(this);
        }
        advance(flight, seconds);
        float throttle = flight.throttle();
        float targetBoost = Math.clamp((throttle - 1) * 10, 0f, 1f);
        float wall = throttle < 0.8f ? 0 : 0.16f + 0.29f * Math.clamp((throttle - 0.8f) * 5, 0f, 1f);
        float chamber = flight.afterburner() ? 0.75f + 0.15f * targetBoost : 0;
        float tail = flight.afterburner() ? 0.12f + 0.055f * targetBoost : 0;
        boolean changing = wall != wallAlpha || chamber != chamberAlpha || tail != plumeAlpha || targetBoost != boost;
        wallAlpha = fade(wallAlpha, wall, seconds, 0.14f);
        chamberAlpha = fade(chamberAlpha, chamber, seconds, 0.085f);
        plumeAlpha = fade(plumeAlpha, tail, seconds, 0.085f);
        boost = fade(boost, targetBoost, seconds, 0.085f);
        playback(burner, wallAlpha > 0);
        playback(plume, chamberAlpha > 0 || plumeAlpha > 0);
        var inside = burner == null ? null : burner.instance();
        var outside = plume == null ? null : plume.instance();
        if (inside != lastBurner || outside != lastPlume || changing) {
            lastBurner = inside;
            lastPlume = outside;
            if (inside != null || outside != null) Exhaust.update(inside, outside, wallAlpha, chamberAlpha, plumeAlpha, boost);
        }
    }

    private static float fade(float current, float target, float seconds, float timeConstant) {
        float next = current + (target - current) * (float) -Math.expm1(-Math.max(0, seconds) / timeConstant);
        return Math.abs(next - target) < 0.001f ? target : next;
    }

    public static final int PLUME_SEGMENTS = 46;
    public static final int MACH_RINGS = 5;
    public static final int HEAT_LAYERS = 12;

    public static float plumeLength(float boost) {
        return 1.1f + 3.73f * boost;
    }

    public static float ringPosition(int index) {
        return (6 + 8 * index) / (float) PLUME_SEGMENTS;
    }

    private static final class Exhaust {
        private static float attenuation(float progress) {
            float remaining = 1 - progress;
            return 0.025f + 0.975f * remaining * remaining;
        }

        static void update(FxHandle inside, FxHandle outside, float wallAlpha, float chamberAlpha, float plumeAlpha, float boost) {
            var color = new org.joml.Vector4f(1, 1, 1, wallAlpha);
            if (inside instanceof com.lowdragmc.entitystudio.client.fx.PhotonFxInstance glow) {
                for (int index = 0; index < 2; index++) {
                    if (glow.object("glow" + index) instanceof com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter emitter) {
                        emitter.setRGBAColor(color);
                    }
                }
                for (int index = 0; index < HEAT_LAYERS; index++) {
                    if (glow.object("heat" + index) instanceof com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter emitter) {
                        float progress = index / (HEAT_LAYERS - 1f);
                        float extent = 1.65f + 3.7f * boost;
                        emitter.transform().localPosition(new Vector3f(0, 0, 0.55f + extent * progress));
                        color.w = (0.42f * wallAlpha + 0.65f * chamberAlpha) * (1 - 0.9f * progress);
                        emitter.setRGBAColor(color);
                    }
                }
            }
            if (outside instanceof com.lowdragmc.entitystudio.client.fx.PhotonFxInstance flame) {
                color.w = chamberAlpha;
                for (int index = 0; index < 3; index++) {
                    if (flame.object("chamber" + index) instanceof com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter emitter) {
                        emitter.setRGBAColor(color);
                    }
                }
                float length = plumeLength(boost);
                for (int index = 0; index <= PLUME_SEGMENTS; index++) {
                    if (flame.object("plume" + index) instanceof com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter emitter) {
                        float progress = index / (float) PLUME_SEGMENTS;
                        emitter.transform().localPosition(new Vector3f(0, 0, length * progress));
                        color.w = plumeAlpha * attenuation(progress);
                        emitter.setRGBAColor(color);
                        if (index % 2 == 0 && flame.object("light" + index) instanceof com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter light) {
                            light.transform().localPosition(new Vector3f(0, 0, length * progress));
                            color.w *= 0.52f;
                            light.setRGBAColor(color);
                        }
                    }
                }
                for (int index = 0; index < MACH_RINGS; index++) {
                    if (flame.object("mach" + index) instanceof com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter emitter) {
                        float progress = ringPosition(index);
                        emitter.transform().localPosition(new Vector3f(0, 0, length * progress));
                        float intensity = plumeAlpha * attenuation(progress);
                        color.w = 0.83f * intensity;
                        emitter.setRGBAColor(color);
                        for (int slice = -3; slice <= 3; slice++) {
                            if (flame.object("shock" + index + "_" + slice) instanceof com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter shock) {
                                float offset = progress + slice * 0.8f / PLUME_SEGMENTS;
                                shock.transform().localPosition(new Vector3f(0, 0, length * offset));
                                color.w = intensity * (1.55f - 0.44f * Math.abs(slice));
                                shock.setRGBAColor(color);
                            }
                        }
                    }
                }
            }
        }
    }

    private static void playback(FxPlayer player, boolean enabled) {
        if (player == null || player.isPlaying() == enabled) return;
        if (enabled) player.play();
        else player.stop(true);
    }

    @Override
    public void updateTick(float seconds) {
        if (flight == null) return;
        for (int index = 0; index < current.length; index++) {
            previous[index] = sampled ? current[index] : flight.deflection(index);
            current[index] = flight.deflection(index);
        }
        sampled = true;
    }

    public float renderDeflection(int index, float partialTicks) {
        if (!sampled) return flight == null ? 0 : flight.deflection(index);
        return previous[index] + Math.clamp(partialTicks, 0f, 1f) * (current[index] - previous[index]);
    }

    void advance(FlightComponent plane, float seconds) {
        float partial = FrameTime.partialTicks();
        for (int index = 0; index < progress.length; index++) {
            deflections[index] = renderDeflection(index, partial);
            if (clips[index] == null || clips[index].duration() <= 0) continue;
            float target = switch (index) {
                case 0 -> plane.canopyOpen() ? 1 : 0;
                case 1 -> plane.afterburner() ? 1 : 0;
                case 2 -> plane.braking() ? 1 : 0;
                default -> plane.gearUp() ? 1 : 0;
            };
            float step = 2 * Math.max(0, seconds) / clips[index].duration();
            progress[index] += Math.clamp(target - progress[index], -step, step);
        }
    }

    @Override
    public long priority() { return 0; }

    @Override
    public void apply(Skeleton skeleton, LocalPose pose) {
        for (int index = 0; index < clips.length; index++) {
            var clip = clips[index];
            if (clip == null) continue;
            if (bound != skeleton) bindings[index] = ClipBinding.bind(clip, skeleton);
            clip.sampleWithin(progress[index] * clip.duration() * 0.5f, bindings[index], pose, cursors[index]);
        }
        var bones = bound == skeleton ? null : new BoneName[]{leftInner, leftOuter, rightInner, rightOuter, leftFore, rightFore, rudder};
        for (int index = 0; index < joints.length; index++) {
            if (bound != skeleton) {
                joints[index] = skeleton.indexOf(bones[index].name());
                if (joints[index] < 0) continue;
                var bind = skeleton.bindComponentTransform(joints[index], new Matrix4f(), new Matrix4f());
                axes[index] = index == 6 ? new Vector3f(0, -1, 0)
                        : bind.getUnnormalizedRotation(new Quaternionf()).transformInverse(new Vector3f(1, 0, 0)).normalize();
            }
            int joint = joints[index];
            if (joint < 0) continue;
            pose.getRotation(joint, turn).rotateAxis((float) Math.toRadians(deflections[index / 2]), axes[index]);
            pose.setRotation(joint, turn.x, turn.y, turn.z, turn.w);
            if (index == 6) appliedRudder = deflections[3];
        }
        bound = skeleton;
    }

    private void detach() {
        if (animation != null) animation.removeRigLayer(this);
        animation = null;
        playback(burner, false);
        playback(plume, false);
        burner = plume = null;
        lastBurner = lastPlume = null;
        wallAlpha = chamberAlpha = plumeAlpha = boost = 0;
        flight = null;
        sampled = false;
        bound = null;
    }

    @Override
    public void onDisable() { detach(); }
}
