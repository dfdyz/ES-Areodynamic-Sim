package com.dfdyz.esareosim.mixin;

import com.dfdyz.esareosim.es.component.FlightComponent;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerGamePacketListenerImpl.class)
public abstract class AircraftVehicleMixin {
    @WrapOperation(method = "handleMoveVehicle", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;getControllingPassenger()Lnet/minecraft/world/entity/LivingEntity;"))
    private LivingEntity esAreoSim$serverPhysics(Entity vehicle, Operation<LivingEntity> original) {
        return vehicle instanceof StudioEntity studio && FlightComponent.ID.equals(studio.prefabRef())
                ? null : original.call(vehicle);
    }
}
