package com.dfdyz.esareosim.es.component;

import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class HeadingControl {
    private static final float PITCH_REFERENCE_PRESSURE_PA = 1050f;
    private static final float ROLL_REFERENCE_PRESSURE_PA = 1450f;
    private static final float ROLL_TRIM_PER_RADIAN_PER_SECOND = 0.6f;
    private final Vector3f previousVelocity = new Vector3f();
    private boolean sampled;
    private float load = 1;

    public record TargetRates(float pitch, float yaw, float roll) {
        public static final TargetRates ZERO = new TargetRates(0, 0, 0);
        public TargetRates command(int keys, FlightComponent config, float limit) {
            return new TargetRates(axis(keys, 4, pitch, config.keyboardPitchRate) * limit,
                    axis(keys, 64, yaw, config.keyboardYawRate) * limit,
                    axis(keys, 16, roll, config.keyboardRollRate) * limit);
        }

        private static float axis(int keys, int positive, float mouse, float maximum) {
            int negative = positive << 1;
            if ((keys & (positive | negative)) == 0) return mouse;
            return ((keys & positive) != 0 ? maximum : 0) - ((keys & negative) != 0 ? maximum : 0);
        }
    }

    public record Surfaces(float pitch, float yaw, float roll) {}

    private final RatePid pitch = new RatePid();
    private final RatePid yaw = new RatePid();
    private final RatePid roll = new RatePid();
    static final int HISTORY_SIZE = 23;

    void save(float[] history) {
        history[0] = sampled ? 1 : 0;
        history[1] = load;
        history[2] = previousVelocity.x;
        history[3] = previousVelocity.y;
        history[4] = previousVelocity.z;
        pitch.save(history, 5);
        yaw.save(history, 11);
        roll.save(history, 17);
    }

    void restore(float[] history) {
        sampled = history[0] != 0;
        load = sampled ? history[1] : 1;
        previousVelocity.set(history[2], history[3], history[4]);
        pitch.restore(history, 5);
        yaw.restore(history, 11);
        roll.restore(history, 17);
    }

    private static final class RatePid {
        private float integral, derivative, filtered, previousOutput;
        private float previous = Float.NaN;

        void save(float[] history, int start) {
            history[start] = integral;
            history[start + 1] = derivative;
            history[start + 2] = filtered;
            history[start + 3] = previousOutput;
            history[start + 4] = Float.isFinite(previous) ? previous : 0;
            history[start + 5] = Float.isFinite(previous) ? 1 : 0;
        }

        void restore(float[] history, int start) {
            integral = history[start];
            derivative = history[start + 1];
            filtered = history[start + 2];
            previousOutput = history[start + 3];
            previous = history[start + 5] != 0 ? history[start + 4] : Float.NaN;
        }

        void reset() {
            integral = derivative = filtered = previousOutput = 0;
            previous = Float.NaN;
        }

        float update(float target, float measured, float seconds, float kp, float ki, float kd, float filterMs) {
            return update(target, measured, seconds, kp, ki, kd, filterMs, 0);
        }

        float update(float target, float measured, float seconds, float kp, float ki, float kd, float filterMs, float feedForward) {
            float error = target - measured;
            if (Float.isFinite(previous)) {
                float slope = (measured - previous) / seconds;
                derivative += (slope - derivative) * seconds / (0.04f + seconds);
            }
            previous = measured;
            float output = kp * error - kd * derivative + feedForward;
            if (ki == 0) integral = 0;
            float candidate = unit(integral + ki * error * seconds);
            if ((output + candidate) * Math.signum(error) <= 1) integral = candidate;
            float requested = unit(output + integral);
            if (filterMs <= 0) filtered = requested;
            else {
                float weight = seconds / (0.002f * filterMs + seconds);
                filtered += weight * (requested + previousOutput - 2 * filtered);
            }
            previousOutput = requested;
            return unit(filtered);
        }
    }

    public Surfaces track(TargetRates target, Vector3f measured, float seconds, FlightComponent gains) {
        return track(target, measured, seconds, gains, 0);
    }

    Surfaces track(TargetRates target, Vector3f measured, float seconds, FlightComponent gains, float pressure) {
        if (!(seconds > 0) || !Float.isFinite(seconds) || !measured.isFinite()) {
            resetRates();
            return new Surfaces(0, 0, 0);
        }
        float pitchGain = PITCH_REFERENCE_PRESSURE_PA / Math.max(PITCH_REFERENCE_PRESSURE_PA, pressure);
        float rollGain = ROLL_REFERENCE_PRESSURE_PA / Math.max(ROLL_REFERENCE_PRESSURE_PA, pressure);
        float rollTrim = Math.min(gains.rollKp, ROLL_TRIM_PER_RADIAN_PER_SECOND * (float) Math.sqrt(rollGain));
        return new Surfaces(pitch.update(target.pitch, measured.x, seconds, gains.pitchKp * pitchGain, gains.pitchKi * pitchGain, gains.pitchKd * pitchGain, gains.pitchFilterMs),
                yaw.update(target.yaw, measured.y, seconds, gains.yawKp, gains.yawKi, gains.yawKd, gains.yawFilterMs),
                roll.update(target.roll, measured.z, seconds, gains.rollKp * rollGain, gains.rollKi,
                        gains.rollKd * rollGain * rollGain, gains.rollFilterMs, target.roll * rollTrim * (1 - rollGain)));
    }

    void resetRates() {
        pitch.reset();
        yaw.reset();
        roll.reset();
    }

    static float throttleRequest(float current, float scroll, float sensitivity) {
        if (current > 1 && scroll < 0) return 1;
        float next = Math.min(current + scroll * Math.clamp(sensitivity, 0.1f, 25f) / 100, 1.1f);
        if (Math.abs(next) < 0.00001f) return 0;
        return Math.abs(next - 1) < 0.00001f ? 1 : next;
    }

    public static float slew(float current, float target, float travel, float step) {
        return current + Math.clamp(Math.clamp(target, -travel, travel) - current, -step, step);
    }

    public static float horizonRollRate(Quaternionf orientation, float maximumRate) {
        var up = orientation.transformInverse(new Vector3f(0, 1, 0));
        if (up.x * up.x + up.y * up.y < 1e-6f) return 0;
        return Math.clamp(-4f * (float) Math.atan2(up.x, up.y), -maximumRate, maximumRate);
    }

    public static TargetRates steer(Vector3f local, FlightComponent config, boolean ground) {
        float boundary = Math.clamp(config.boundary, 0f, 80f);
        float lead = Math.clamp(config.lead, 1f, 90f);
        float lateral = local.x;
        float vertical = local.y;
        float forward = -local.z;
        float radius = (float) Math.hypot(lateral, vertical);
        float error = (float) Math.atan2(radius, forward);
        if (radius < 0.0001f && forward < 0) lateral = 0.0001f;
        float sectorDistance = vertical + Math.abs(lateral) * (float) Math.tan(Math.toRadians(boundary));
        boolean upper = sectorDistance >= 0;
        float rollError = (float) Math.atan2(-lateral, vertical);
        float maneuver = smoothStep((error - 0.035f) / 0.16f);
        float blend = ground ? 0 : maneuver * smoothStep(sectorDistance / 0.025f);
        float roll = blend * config.mouseRollGain * rollError;
        float pitchAxisError = (float) Math.toDegrees(Math.atan2(Math.abs(lateral), upper ? vertical : -vertical));
        float pitchGate = Math.clamp((lead - pitchAxisError) / Math.min(lead, 12f), 0f, 1f);
        float pitchError = (float) Math.atan2(vertical, Math.max(0.001f, forward));
        float yawError = (float) Math.atan2(-lateral, Math.max(0.001f, forward));
        float pitch = (1 - maneuver * (1 - pitchGate)) * config.mousePitchGain * pitchError;
        float yaw = config.mouseYawGain * yawError;
        return new TargetRates(unit(pitch) * config.mousePitchRate,
                unit(yaw) * config.mouseYawRate, unit(roll) * config.mouseRollRate);
    }

    public void reset() {
        resetRates();
        sampled = false;
        load = 1;
    }

    public float authority(Quaternionf rotation, Vector3f velocity, float seconds, float alphaLimit, float loadLimit, float gravity) {
        var world = rotation.transform(velocity, new Vector3f());
        if (sampled && seconds > 0) {
            var acceleration = world.sub(previousVelocity, new Vector3f()).div(seconds).add(0, gravity, 0);
            float normal = rotation.transformInverse(acceleration).y / 9.81f;
            load += (normal - load) * Math.min(1, seconds * 8);
        }
        sampled = true;
        previousVelocity.set(world);
        float speed = velocity.length();
        float alpha = speed < 8 ? 0 : (float) Math.toDegrees(Math.atan2(-velocity.y, Math.max(1, -velocity.z)));
        return limit(alpha, load, alphaLimit, loadLimit);
    }

    public static float limit(float alpha, float load, float alphaLimit, float loadLimit) {
        float margin = Math.min(1 - Math.abs(alpha) / alphaLimit, 1 - Math.abs(load) / loadLimit);
        return Math.clamp(margin * 3, 0f, 1f);
    }

    private static float smoothStep(float value) {
        float fraction = Math.clamp(value, 0f, 1f);
        return fraction * fraction * (3 - 2 * fraction);
    }

    private static float unit(float value) { return Math.clamp(value, -1f, 1f); }
}
