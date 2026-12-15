package com.dfdyz.esareosim.es.component;

import com.lowdragmc.entitystudio.core.movement.*;
import java.util.List;

final class FlightMode implements MovementMode {
    static final String ID = "es_areo_sim:flight";

    public String id() { return ID; }
    public List<MoveStateBlockType<?>> stateBlocks() { return List.of(FlightState.TYPE); }
    public List<MoveIntentBlockType<?>> inputBlocks() { return List.of(FlightIntent.TYPE); }
    public boolean clearsFallDistance(MoveState state) { return true; }

    public void generateMove(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {
        out.velocity.set(state.velocity);
        out.delta.set(state.velocity).mul(input.dt);
    }

    public void simulate(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove proposed,
                         MoveExecutor executor, MoveExecutor.SweepResult scratch) {
        scratch.reset();
        proposed.angularYaw = proposed.angularPitch = proposed.angularRoll = 0;
        var physical = env.blackboard.tryGet(ID, FlightPhysicsTarget.class);
        if (physical != null && input.dt > 0) {
            physical.prepare(input.peekIntentBlock(FlightIntent.TYPE), input.dt);
        }
    }
}
