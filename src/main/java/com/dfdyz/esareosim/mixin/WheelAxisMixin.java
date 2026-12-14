package com.dfdyz.esareosim.mixin;

import com.dfdyz.esareosim.es.component.FlightInputComponent;
import com.dfdyz.esareosim.es.component.FlightKeys;
import com.lowdragmc.entitystudio.client.input.ClientKeys;
import com.lowdragmc.entitystudio.runtime.input.InputValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ClientKeys.class, remap = false)
public abstract class WheelAxisMixin {
    @Inject(method = "axis", at = @At("HEAD"), cancellable = true)
    private static void esAreoSim$wheel(String name, CallbackInfoReturnable<ClientKeys.Sample> result) {
        if (FlightInputComponent.WHEEL.equals(name)) {
            result.setReturnValue(new ClientKeys.Sample(InputValue.of(FlightKeys.wheel()), 0, 0));
        }
    }
}
