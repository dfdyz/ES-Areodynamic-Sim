package com.dfdyz.esareosim.es.component;

import com.lowdragmc.entitystudio.client.input.ESInputRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.input.KeyCatalogue;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid = "es_areo_sim", value = Dist.CLIENT)
public final class FlightKeys {
    private static FlightComponent active;
    private static double fov = 70;
    private static float wheel;

    public static float wheel() { return wheel; }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void clearWheel(RenderFrameEvent.Pre event) { wheel = 0; }

    private static FlightComponent current() {
        var player = Minecraft.getInstance().player;
        var vehicle = player == null ? null : player.getControlledVehicle();
        var plane = vehicle == null ? null : ESEntityRuntime.find(vehicle, FlightComponent.class);
        var input = plane == null ? null : plane.owner().getComponent(FlightInputComponent.class);
        if (input == null || !input.isActive() || !plane.isActive()) plane = null;
        if (plane != active) {
            active = plane;
            wheel = 0;
        }
        return plane;
    }

    @SubscribeEvent
    public static void leave(ClientTickEvent.Post event) {
        if (active != null) current();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void scroll(InputEvent.MouseScrollingEvent event) {
        var plane = current();
        if (plane == null || Minecraft.getInstance().screen != null) return;
        event.setCanceled(true);
        float delta = (float) event.getScrollDeltaY();
        if (Float.isFinite(delta)) wheel += delta;
    }

    @SubscribeEvent
    public static void keyboard(InputEvent.Key event) {
        var minecraft = Minecraft.getInstance();
        if (minecraft.screen != null || event.getAction() == GLFW.GLFW_RELEASE || current() == null) return;
        var context = active.owner().getComponent(InputContextComponent.class);
        if (context == null) return;
        for (var mapping : new net.minecraft.client.KeyMapping[]{minecraft.options.keyDrop, minecraft.options.keyInventory}) {
            if (!mapping.matches(event.getKey(), event.getScanCode())) continue;
            for (var binding : ESInputRuntime.get().bindingsForDebug()) {
                if (binding.status() == ESInputRuntime.BindingStatus.LIVE && binding.contextRef().equals(context.contextRef())
                        && KeyCatalogue.physicalKey(binding.key()).id().equals(mapping.getKey().getName())) {
                    while (mapping.consumeClick()) {}
                    break;
                }
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void lens(ViewportEvent.ComputeFov event) {
        if (event.usedConfiguredFov()) fov = event.getFOV();
    }

    @SubscribeEvent
    public static void indicator(RenderGuiLayerEvent.Pre event) {
        if (!event.getName().equals(VanillaGuiLayers.CROSSHAIR)) return;
        var minecraft = Minecraft.getInstance();
        var plane = current();
        if (plane == null || minecraft.options.getCameraType().isMirrored()) return;
        var input = plane.owner().getComponent(FlightInputComponent.class);
        if (!input.showIndicator) return;
        event.setCanceled(true);
        var camera = minecraft.gameRenderer.getMainCamera();
        var graphics = event.getGuiGraphics();
        int halfWidth = graphics.guiWidth() / 2;
        int halfHeight = graphics.guiHeight() / 2;
        double focal = halfHeight / Math.tan(Math.toRadians(fov * 0.5));
        for (int index = 0; index < 2; index++) {
            var direction = index == 0 ? plane.owner().levelRotation().transform(new Vector3f(0, 0, -1)) : input.target();
            camera.rotation().transformInverse(direction);
            double scale = focal / Math.max(0.001f, -direction.z);
            scale = Math.min(scale, Math.min((halfWidth - 12) / Math.max(0.001f, Math.abs(direction.x)),
                    (halfHeight - 12) / Math.max(0.001f, Math.abs(direction.y))));
            int centerX = halfWidth + (int) Math.round(direction.x * scale);
            int centerY = halfHeight - (int) Math.round(direction.y * scale);
            if (index == 0) {
                graphics.fill(centerX - 11, centerY, centerX - 3, centerY + 1, 0xff8dffcc);
                graphics.fill(centerX + 4, centerY, centerX + 12, centerY + 1, 0xff8dffcc);
                graphics.fill(centerX, centerY - 5, centerX + 1, centerY + 2, 0xff8dffcc);
            } else {
                for (int point = 0; point < 56; point++) {
                    double angle = point * Math.PI / 28;
                    int pixelX = centerX + (int) Math.round(7 * Math.cos(angle));
                    int pixelY = centerY + (int) Math.round(7 * Math.sin(angle));
                    graphics.fill(pixelX, pixelY, pixelX + 1, pixelY + 1, 0xffffdc42);
                }
                graphics.fill(centerX, centerY, centerX + 1, centerY + 1, 0xffffdc42);
            }
        }
    }

    static void status(FlightComponent plane, Player pilot) {
        if (pilot.tickCount % 4 == 0) {
            pilot.displayClientMessage(Component.translatable("es_areo_sim.flight.status", (plane.afterburner() ? "AB " : "") + Math.round(plane.throttle() * 100),
                    plane.speed(), Math.round(plane.hostEntity().getY()), plane.gearUp() ? "↑" : "↓", plane.braking() ? "ON" : "OFF",
                    plane.canopyOpen() ? "↑" : "↓"), true);
        }
    }
}
