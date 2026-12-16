package com.dfdyz.esareosim.es.component;

import com.lowdragmc.entitystudio.core.movement.MoveStateBlock;
import com.lowdragmc.entitystudio.core.movement.MoveStateBlockType;
import com.lowdragmc.entitystudio.core.movement.MoveStateBlocks;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import java.util.Arrays;
import org.joml.Vector3f;

final class FlightState implements MoveStateBlock {
    private static final int WATCHED = ESStateField.NET | ESStateField.SAVE;
    static final MoveStateBlockType<FlightState> TYPE = MoveStateBlocks.register("es_areo_sim:flight", FlightState::new,
            ESStateSchema.<FlightState>builder()
                    .vec3f("panels", WATCHED, frame -> frame.panels)
                    .f32("rudder", WATCHED, frame -> frame.rudder, (frame, value) -> frame.rudder = value)
                    .f32("actualThrottle", ESStateField.NET, frame -> frame.throttle, (frame, value) -> frame.throttle = value)
                    .varInt("liveSwitches", ESStateField.NET, frame -> frame.switches, (frame, value) -> frame.switches = value)
                    .f32("throttle", ESStateField.SAVE, frame -> frame.commandedThrottle,
                            (frame, value) -> frame.commandedThrottle = Math.clamp(Float.isFinite(value) ? value : 0, 0, 1.1f))
                    .varInt("switches", ESStateField.SAVE, frame -> frame.switches & FlightIntent.SWITCHES,
                            (frame, value) -> frame.switches = (frame.switches & ~FlightIntent.SWITCHES) | (value & FlightIntent.SWITCHES))
                    .f32("extension", ESStateField.SAVE, frame -> frame.extension, (frame, value) -> frame.extension = value)
                    .custom("controller", ESStateField.SAVE, (frame, out) -> {
                        for (float value : frame.history) out.f32(value);
                    }, (frame, in) -> {
                        for (int index = 0; index < frame.history.length; index++) frame.history[index] = in.f32();
                    }).build());
    final Vector3f panels = new Vector3f();
    final float[] history = new float[HeadingControl.HISTORY_SIZE];
    float rudder, throttle, commandedThrottle;
    float extension = 1;
    int switches;

    public void copyFrom(MoveStateBlock other) {
        var frame = (FlightState) other;
        panels.set(frame.panels);
        rudder = frame.rudder;
        throttle = frame.throttle;
        commandedThrottle = frame.commandedThrottle;
        extension = frame.extension;
        switches = frame.switches;
        System.arraycopy(frame.history, 0, history, 0, history.length);
    }

    public boolean matches(MoveStateBlock other) {
        return other instanceof FlightState frame && panels.equals(frame.panels) && rudder == frame.rudder
                && throttle == frame.throttle && switches == frame.switches && commandedThrottle == frame.commandedThrottle
                && extension == frame.extension
                && Arrays.equals(history, frame.history);
    }

    public void reset() {
        panels.zero();
        rudder = throttle = commandedThrottle = 0;
        switches = 0;
        extension = 1;
        Arrays.fill(history, 0);
    }
}
