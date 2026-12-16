package com.dfdyz.esareosim.es.component;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.input.TriggerEvent;
import com.lowdragmc.entitystudio.client.input.ClientKeys;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.prefab.*;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

@ScriptClass(category = "es_input")
public final class FlightInputComponent extends PlayerInputComponent {
    public static final String TYPE = "es_areo_sim:flight_input";
    public static final String WHEEL = "es_areo_sim.wheel";

    private static AssetRef input(String name) {
        return AssetRef.of("file(./ldlib2/assets/es_areo_sim/input/" + name + ".es_input_action.nbt)");
    }

    @Configurable(name = "es_areo_sim.flight.pitch") @ESAssetRef(ESAssetKinds.INPUT_ACTION_ID)
    private AssetRef pitch = input("pitch");
    @Configurable(name = "es_areo_sim.flight.roll") @ESAssetRef(ESAssetKinds.INPUT_ACTION_ID)
    private AssetRef roll = input("roll");
    @Configurable(name = "es_areo_sim.flight.yaw") @ESAssetRef(ESAssetKinds.INPUT_ACTION_ID)
    private AssetRef yaw = input("yaw");
    @Configurable(name = "es_areo_sim.flight.horizontal") @ESAssetRef(ESAssetKinds.INPUT_ACTION_ID)
    private AssetRef horizontal = input("horizontal");
    @Configurable(name = "es_areo_sim.flight.vertical") @ESAssetRef(ESAssetKinds.INPUT_ACTION_ID)
    private AssetRef vertical = input("vertical");
    @Configurable(name = "es_areo_sim.flight.throttle") @ESAssetRef(ESAssetKinds.INPUT_ACTION_ID)
    private AssetRef throttle = input("throttle");
    @Configurable(name = "es_areo_sim.flight.gear") @ESAssetRef(ESAssetKinds.INPUT_ACTION_ID)
    private AssetRef gear = input("gear");
    @Configurable(name = "es_areo_sim.flight.canopy") @ESAssetRef(ESAssetKinds.INPUT_ACTION_ID)
    private AssetRef canopy = input("canopy");
    @Configurable(name = "es_areo_sim.flight.brake") @ESAssetRef(ESAssetKinds.INPUT_ACTION_ID)
    private AssetRef brake = input("brake");
    @Configurable(name = "es_areo_sim.flight.sensitivity") @ConfigNumber(range = {0.01, 1})
    public float mouseSensitivity = 0.15f;
    @Configurable(name = "es_areo_sim.flight.hud")
    public boolean showIndicator = true;

    private transient int session;
    private transient float targetYaw, targetPitch;
    private transient float lookYaw, lookPitch;
    private transient int switches;
    private transient float commandedThrottle;

    @Override
    public String type() { return TYPE; }

    @Override
    public boolean steeredHere() {
        var host = hostEntity();
        return host != null && host.level().isClientSide() && host.getControllingPassenger() instanceof Player player && player.isLocalPlayer();
    }

    private float value(AssetRef ref) {
        if (ref.isEmpty()) return 0;
        var instance = action(ref.ref());
        return instance != null && instance.fires(TriggerEvent.TRIGGERED) ? instance.value().x() : 0;
    }

    private int axis(AssetRef ref, int positive) {
        float amount = value(ref);
        return amount > 0 ? positive : amount < 0 ? positive << 1 : 0;
    }

    @Override
    public void updateFrame(float seconds) {
        super.updateFrame(seconds);
        if (!steeredHere() || !isActive()) {
            session = 0;
            return;
        }
        var flight = owner().getComponent(FlightComponent.class);
        if (flight == null || !flight.isActive()) return;
        if (!acquire()) return;
        float yawDelta = mouseSensitivity * value(horizontal);
        float pitchDelta = mouseSensitivity * value(vertical);
        if (ClientKeys.sample(KeySpec.raw("key.keyboard.c")).value().x() > 0) {
            lookYaw = Mth.wrapDegrees(lookYaw + yawDelta);
            lookPitch = Math.clamp(lookPitch + pitchDelta, -85f, 85f);
        } else {
            setTargetAngles(targetYaw + yawDelta, targetPitch + pitchDelta);
            lookYaw = targetYaw;
            lookPitch = targetPitch;
        }
        var driver = hostEntity().getControllingPassenger();
        if (driver != null) {
            float yaw = driver.getYRot() + Mth.wrapDegrees(lookYaw - driver.getYRot());
            driver.yRotO = yaw;
            driver.setYRot(yaw);
            driver.setYHeadRot(yaw);
            driver.xRotO = lookPitch;
            driver.setXRot(lookPitch);
        }
        float scroll = value(throttle);
        if (!flight.wheelsDownOnGround()) switches &= ~FlightIntent.WHEEL_BRAKE;
        if (scroll != 0 && Float.isFinite(scroll)) {
            scroll = Math.clamp(scroll, -120f, 120f);
            if (scroll > 0 && (switches & FlightIntent.WHEEL_BRAKE) != 0) {
                switches &= ~FlightIntent.WHEEL_BRAKE;
                scroll = Math.max(0, scroll - 1);
            }
            float next = HeadingControl.throttleRequest(commandedThrottle, scroll, flight.wheelSensitivity);
            if (flight.wheelsDownOnGround() && next < 0) switches |= FlightIntent.WHEEL_BRAKE;
            commandedThrottle = Math.max(0, next);
        }
        if (value(gear) != 0) switches ^= 256;
        if (value(canopy) != 0) switches ^= 512;
        if (value(brake) != 0) switches ^= 1024;
    }

    private boolean acquire() {
        var seat = owner().getComponentInChildren(SeatComponent.class);
        if (seat == null || seat.session == 0) return false;
        if (session == seat.session) return true;
        switches = seat.initialSwitches;
        commandedThrottle = seat.initialThrottle;
        var forward = owner().levelRotation().transform(new Vector3f(0, 0, -1));
        setTargetAngles((float) Math.toDegrees(Math.atan2(-forward.x, forward.z)),
                (float) -Math.toDegrees(Math.asin(Math.clamp(forward.y, -1f, 1f))));
        lookYaw = targetYaw;
        lookPitch = targetPitch;
        session = seat.session;
        return true;
    }

    @ScriptCallable
    public void setTargetAngles(float azimuth, float elevation) {
        if (!Float.isFinite(azimuth) || !Float.isFinite(elevation)) return;
        targetYaw = Mth.wrapDegrees(azimuth);
        targetPitch = Math.clamp(elevation, -85f, 85f);
    }

    @ScriptCallable(pure = true)
    public float targetYaw() { return targetYaw; }
    @ScriptCallable(pure = true)
    public float targetPitch() { return targetPitch; }
    @ScriptCallable(pure = true)
    public Vector3f target() { return Vec3.directionFromRotation(targetPitch, targetYaw).toVector3f(); }

    @Override
    protected void onProduceInput(int simTick, MoveIntentBuilder out) {
        if (!steeredHere() || !acquire()) return;
        var intent = out.block(FlightIntent.TYPE);
        intent.session = session;
        intent.keys = axis(pitch, 4) | axis(roll, 16) | axis(yaw, 64) | switches;
        intent.heading.set(target());
        intent.throttle = commandedThrottle;
    }
}
