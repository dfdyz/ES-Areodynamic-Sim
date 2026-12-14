package com.dfdyz.esareosim.mixin;

import com.dfdyz.esareosim.es.component.FlightInputComponent;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.lowdragmc.entitystudio.runtime.input.KeyCatalogue;
import com.lowdragmc.entitystudio.runtime.input.KeyKind;
import java.util.ArrayList;
import java.util.List;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = KeyCatalogue.class, remap = false)
public abstract class WheelCatalogueMixin {
    @ModifyReturnValue(method = "candidates", at = @At("RETURN"))
    private static List<String> esAreoSim$offerWheel(List<String> original, KeyKind kind) {
        if (kind != KeyKind.AXIS) return original;
        var axes = new ArrayList<>(original);
        axes.add(FlightInputComponent.WHEEL);
        return List.copyOf(axes);
    }
}
