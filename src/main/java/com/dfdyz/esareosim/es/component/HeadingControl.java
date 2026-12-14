package com.dfdyz.esareosim.es.component;

import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class HeadingControl {
    private final Vector3f previousVelocity = new Vector3f();
    private boolean sampled;
    private float load = 1;

    public record Demand(float pitch, float yaw, float roll) {}

    public static float throttle(float current, float scroll, float sensitivity) {
        if (current > 1 && scroll < 0) return 1;
        float next = Math.clamp(current + scroll * Math.clamp(sensitivity, 0.1f, 25f) / 100, 0f, 1.1f);
        return Math.abs(next - 1) < 0.00001f ? 1 : next;
    }

    public static float slew(float current, float target, float travel, float step) {
        return current + Math.clamp(Math.clamp(target, -travel, travel) - current, -step, step);
    }

    public static Demand steer(Vector3f local, Vector3f rates, float boundary, float lead, boolean ground) {
        float lateral = local.x;
        float vertical = local.y;
        float forward = -local.z;
        float radius = (float) Math.hypot(lateral, vertical);
        float error = (float) Math.atan2(radius, forward);
        if (radius < 0.0001f && forward < 0) lateral = 0.0001f;
        boolean upper = vertical >= -Math.abs(lateral) * Math.tan(Math.toRadians(boundary));
        float rollError = (float) Math.atan2(-lateral, vertical);
        float blend = upper && !ground ? Math.clamp((error - 0.035f) / 0.16f, 0f, 1f) : 0;
        float roll = blend * (2.2f * rollError - 0.65f * rates.z);
        float pitchAxisError = (float) Math.toDegrees(Math.atan2(Math.abs(lateral), upper ? vertical : -vertical));
        float pitchGate = Math.clamp((lead - pitchAxisError) / Math.min(lead, 12f), 0f, 1f);
        float pitchError = (float) Math.atan2(vertical, Math.max(0.001f, forward));
        float yawError = (float) Math.atan2(-lateral, Math.max(0.001f, forward));
        float pitch = pitchGate * (4.4f * pitchError - 0.9f * rates.x);
        float yaw = 3.2f * yawError - 0.8f * rates.y;
        return new Demand(unit(pitch), unit(yaw), unit(roll));
    }

    public void reset() {
        sampled = false;
        load = 1;
    }

    float authority(Quaternionf rotation, Vector3f velocity, float seconds, float alphaLimit, float loadLimit, float gravity) {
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
        return limit(speed, alpha, load, alphaLimit, loadLimit);
    }

    public static float limit(float speed, float alpha, float load, float alphaLimit, float loadLimit) {
        float pressure = Math.min(1, 1600f / Math.max(1, speed * speed));
        float margin = Math.min(1 - Math.abs(alpha) / alphaLimit, 1 - Math.abs(load) / loadLimit);
        return pressure * Math.clamp(margin * 3, 0f, 1f);
    }

    private static float unit(float value) { return Math.clamp(value, -1f, 1f); }
}
