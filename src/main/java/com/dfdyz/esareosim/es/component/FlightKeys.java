package com.dfdyz.esareosim.es.component;

import com.lowdragmc.entitystudio.client.input.ESInputRuntime;
import com.lowdragmc.entitystudio.client.runtime.MoverVisualOffset;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.input.KeyCatalogue;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.lowdragmc.lowdraglib2.gui.hud.ModularHudLayer;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import org.joml.Vector3f;
import org.joml.Quaternionf;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid = "es_areo_sim", value = Dist.CLIENT)
public final class FlightKeys {
    private static FlightComponent active;
    private static CameraType previousCamera;
    private static double fov = 70;
    private static float wheel;
    private static ModularUI hud;
    private static final Label[] values = new Label[3];

    @SubscribeEvent
    public static void registerHud(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.BOSS_OVERLAY, ResourceLocation.fromNamespaceAndPath("es_areo_sim", "flight"),
                (ModularHudLayer) () -> {
                    var plane = current();
                    if (plane == null || Minecraft.getInstance().options.hideGui) return null;
                    if (hud == null) {
                        var root = new UIElement();
                        root.layout(layout -> layout.widthPercent(100).heightPercent(100).minWidthPercent(100).minHeightPercent(100));
                        String[] names = {"power", "airspeed", "altitude"};
                        for (int row = 0; row < names.length; row++) {
                            var title = cell(root, 9, row);
                            title.setText(Component.translatable("es_areo_sim.flight." + names[row]));
                            values[row] = cell(root, 66, row);
                        }
                        hud = new ModularUI(UI.of(root));
                    }
                    values[0].setText(Math.round(plane.throttle() * 100) + (plane.afterburner() ? "% AB" : "%"), false);
                    values[1].setText(plane.speedKmh() + " km/h", false);
                    values[2].setText(Math.round(plane.hostEntity().getY()) + " m", false);
                    return hud;
                });
    }

    private static Label cell(UIElement root, int left, int row) {
        var label = new Label();
        label.textStyle(style -> style.textAlignHorizontal(Horizontal.LEFT).textShadow(true).textColor(0xffffffff));
        label.lss("position", "absolute").lss("left", left).lss("top", 9 + 13 * row).lss("width", 55).lss("height", 12);
        root.addChild(label);
        return label;
    }

    public static ModularUI flightHud() { return hud; }

    public static float wheel() { return wheel; }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void clearWheel(RenderFrameEvent.Pre event) { wheel = 0; }

    @SubscribeEvent
    public static void alignPilot(RenderPlayerEvent.Pre event) {
        var rider = event.getEntity();
        var vehicle = rider.getVehicle();
        if (vehicle == null || event.getMultiBufferSource() != Minecraft.getInstance().renderBuffers().bufferSource()) return;
        var seat = ESEntityRuntime.find(vehicle, SeatComponent.class);
        if (seat == null || !seat.isActive() || seat.occupantId() != rider.getId()) return;
        float partial = event.getPartialTick();
        var shift = seat.riderRenderOffset(rider, partial).add(MoverVisualOffset.of(vehicle, partial))
                .subtract(MoverVisualOffset.of(rider, partial));
        var inverseFrame = IESEntity.of(rider).esGravityFrame(partial, new Quaternionf()).conjugate();
        var local = inverseFrame.transform(shift.toVector3f());
        event.getPoseStack().translate(local.x, local.y, local.z);
        float bodyYaw = Mth.rotLerp(partial, rider.yBodyRotO, rider.yBodyRot);
        event.getPoseStack().mulPose(inverseFrame.mul(seat.facing(partial)).rotateY(bodyYaw * Mth.DEG_TO_RAD));
        float hipHeight = (float) rider.getVehicleAttachmentPoint(vehicle).y;
        event.getPoseStack().translate(0, hipHeight, 0);
        event.getPoseStack().scale(0.93f, 0.93f, 0.93f);
        event.getPoseStack().translate(0, -hipHeight, 0);
    }

    private static FlightComponent current() {
        var player = Minecraft.getInstance().player;
        var vehicle = player == null ? null : player.getControlledVehicle();
        var plane = vehicle == null ? null : ESEntityRuntime.find(vehicle, FlightComponent.class);
        var input = plane == null ? null : plane.owner().getComponent(FlightInputComponent.class);
        if (input == null || !input.isActive() || !plane.isActive()) plane = null;
        setActive(plane);
        return plane;
    }

    private static void setActive(FlightComponent plane) {
        if (plane != active) {
            var options = Minecraft.getInstance().options;
            if (plane != null) {
                if (previousCamera == null) previousCamera = options.getCameraType();
                options.setCameraType(CameraType.THIRD_PERSON_BACK);
            } else if (previousCamera != null) {
                options.setCameraType(previousCamera);
                previousCamera = null;
            }
            if (hud != null) hud.onRemoved();
            hud = null;
            active = plane;
            wheel = 0;
        }
    }

    @SubscribeEvent
    public static void updateDriver(ClientTickEvent.Post event) {
        current();
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        setActive(null);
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
            var direction = index == 0 ? plane.owner().levelRotation(FrameTime.partialTicks()).transform(new Vector3f(0, 0, -1)) : input.target();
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
            pilot.displayClientMessage(Component.translatable("es_areo_sim.flight.status", plane.gearUp() ? "↑" : "↓", plane.braking() ? "ON" : "OFF",
                    plane.canopyOpen() ? "↑" : "↓"), true);
        }
    }
}
