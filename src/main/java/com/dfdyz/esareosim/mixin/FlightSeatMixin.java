package com.dfdyz.esareosim.mixin;

import com.dfdyz.esareosim.es.component.FlightComponent;
import com.lowdragmc.entitystudio.client.runtime.MoverVisualOffset;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = MoverVisualOffset.class, remap = false)
public abstract class FlightSeatMixin {
    @Inject(method = "of", at = @At("HEAD"), cancellable = true)
    private static void esAreoSim$seat(Entity entity, float partial, CallbackInfoReturnable<Vec3> result) {
        if (entity instanceof StudioEntity studio && FlightComponent.ID.equals(studio.prefabRef())) {
            var flight = ESEntityRuntime.find(entity, FlightComponent.class);
            if (flight != null && flight.isActive()) result.setReturnValue(flight.renderOffset());
            return;
        }
        if (!(entity instanceof Player) || entity.getVehicle() == null) return;
        var flight = ESEntityRuntime.find(entity.getVehicle(), FlightComponent.class);
        if (flight != null && flight.isActive()) result.setReturnValue(flight.riderRenderOffset(entity, partial));
    }
}
