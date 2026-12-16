package com.dfdyz.esareosim.es.component;

import com.lowdragmc.entitystudio.core.movement.MoveIntentBlock;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlockType;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlocks;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import org.joml.Vector3f;

final class FlightIntent implements MoveIntentBlock {
    static final int SWITCHES = 256 | 512 | 1024;
    static final int WHEEL_BRAKE = 2048;
    static final int WHEEL_CONTACT = 4096;
    static final MoveIntentBlockType<FlightIntent> TYPE = MoveIntentBlocks.register("es_areo_sim:flight", FlightIntent::new,
            ESStateSchema.<FlightIntent>builder()
                    .varInt("keys", ESStateField.NET, input -> input.keys, (input, value) -> input.keys = value)
                    .f32("throttle", ESStateField.NET, input -> input.throttle, (input, value) -> input.throttle = value)
                    .vec3f("heading", ESStateField.NET, input -> input.heading)
                    .varInt("session", ESStateField.NET, input -> input.session, (input, value) -> input.session = value).build());
    int session;
    final Vector3f heading = new Vector3f();
    int keys;
    float throttle;

    public void sanitise() {
        keys &= 252 | SWITCHES | WHEEL_BRAKE;
        throttle = Float.isFinite(throttle) ? Math.clamp(throttle, 0f, 1.1f) : 0;
        if (!heading.isFinite() || Math.abs(heading.lengthSquared() - 1) > 0.01f) heading.zero();
    }

    public void copyFrom(MoveIntentBlock other) {
        var input = (FlightIntent) other;
        session = input.session;
        keys = input.keys;
        throttle = input.throttle;
        heading.set(input.heading);
    }

    public boolean matches(MoveIntentBlock other) {
        return other instanceof FlightIntent input && session == input.session && keys == input.keys && throttle == input.throttle && heading.equals(input.heading);
    }

    public void reset() {
        session = 0;
        keys = 0;
        throttle = 0;
        heading.zero();
    }
}
