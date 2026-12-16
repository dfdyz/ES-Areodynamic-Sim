package com.dfdyz.esareosim.es.component;

import com.lowdragmc.entitystudio.client.input.ESInputRuntime;
import com.lowdragmc.entitystudio.client.runtime.MoverVisualOffset;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.input.KeyCatalogue;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.lowdragmc.lowdraglib2.gui.hud.ModularHudLayer;
import com.lowdragmc.lowdraglib2.gui.texture.SDFRectTexture;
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
import net.minecraft.client.gui.GuiGraphics;
import java.util.LinkedHashMap;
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
    private static final SDFRectTexture HEADING_LINE = SDFRectTexture.of(0xff8dffcc).setRadius(0.5f);
    private static final SDFRectTexture TARGET_RING = SDFRectTexture.of(0).setRadius(7.5f).setStroke(1).setBorderColor(0xffffdc42);
    private static final SDFRectTexture TARGET_DOT = SDFRectTexture.of(0xffffdc42).setRadius(0.6f);
    private static FlightComponent active;
    private static CameraType previousCamera;
    private static double fov = 70;
    private static float wheel;
    private static ModularUI hud;
    private static Label powerTitle;
    private static final LinkedHashMap<String, Notice> notices = new LinkedHashMap<>();
    private static int lastSwitches;
    private static int hudTick;
    private record Notice(Component text, int created, int expires) {}
    private static final Label[] values = new Label[3];

    @SubscribeEvent
    public static void registerHud(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.BOSS_OVERLAY, ResourceLocation.fromNamespaceAndPath("es_areo_sim", "flight_notices"),
                (graphics, timer) -> drawNotices(graphics, timer.getGameTimeDeltaPartialTick(false)));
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
                            if (row == 0) powerTitle = title;
                            title.setText(Component.translatable("es_areo_sim.flight." + names[row]));
                            values[row] = cell(root, 66, row);
                        }
                        hud = new ModularUI(UI.of(root));
                    }
                    boolean stopped = plane.wheelBraking();
                    int color = stopped || plane.afterburner() ? 0xffff4545 : 0xffffffff;
                    powerTitle.setText(Component.translatable(stopped ? "es_areo_sim.flight.wheelBrake" : "es_areo_sim.flight.power"));
                    powerTitle.textStyle(style -> style.textColor(color));
                    values[0].textStyle(style -> style.textColor(color));
                    String percent = Math.round(plane.throttle() * 100) + "%";
                    values[0].setText(stopped ? Component.empty() : plane.afterburner()
                            ? Component.translatable("es_areo_sim.flight.boost", percent) : Component.literal(percent));
                    values[1].setText(plane.speedKmh() + " km/h", false);
                    values[2].setText(Math.round(plane.hostEntity().getY()) + " m", false);
                    return hud;
                });
    }

    private static Label cell(UIElement root, int left, int row) {
        var label = new Label();
        label.textStyle(style -> style.textAlignHorizontal(Horizontal.LEFT).textShadow(true).textColor(0xffffffff));
        label.lss("position", "absolute").lss("left", left).lss("top", 9 + 13 * row).lss("width", row == 0 ? 100 : 55).lss("height", 12);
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
            notices.clear();
            lastSwitches = plane == null ? 0 : plane.frame().switches;
            wheel = 0;
        }
    }

    @SubscribeEvent
    public static void updateDriver(ClientTickEvent.Post event) {
        var plane = current();
        if (plane == null || Minecraft.getInstance().isPaused()) return;
        hudTick++;
        notices.values().removeIf(notice -> notice.expires <= hudTick);
        int changed = lastSwitches ^ plane.frame().switches;
        lastSwitches = plane.frame().switches;
        if ((changed & 256) != 0) notifySwitch("gear", plane.gearUp());
        if ((changed & 1024) != 0) notifySwitch("brake", plane.braking());
        if ((changed & 512) != 0) notifySwitch("canopy", plane.canopyOpen());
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
        var window = minecraft.getWindow();
        double halfWidth = window.getWidth() / (2 * window.getGuiScale());
        double halfHeight = window.getHeight() / (2 * window.getGuiScale());
        double focal = halfHeight / Math.tan(Math.toRadians(fov * 0.5));
        for (int index = 0; index < 2; index++) {
            var direction = index == 0 ? plane.owner().levelRotation(FrameTime.partialTicks()).transform(new Vector3f(0, 0, -1)) : input.target();
            camera.rotation().transformInverse(direction);
            double scale = focal / Math.max(0.001f, -direction.z);
            scale = Math.min(scale, Math.min((halfWidth - 12) / Math.max(0.001f, Math.abs(direction.x)),
                    (halfHeight - 12) / Math.max(0.001f, Math.abs(direction.y))));
            float centerX = (float) (halfWidth + direction.x * scale);
            float centerY = (float) (halfHeight - direction.y * scale);
            if (index == 0) {
                HEADING_LINE.draw(graphics, 0, 0, centerX - 11.5f, centerY - 0.5f, 8, 1, 0);
                HEADING_LINE.draw(graphics, 0, 0, centerX + 3.5f, centerY - 0.5f, 8, 1, 0);
                HEADING_LINE.draw(graphics, 0, 0, centerX - 0.5f, centerY - 5.5f, 1, 7, 0);
            } else {
                TARGET_RING.draw(graphics, 0, 0, centerX - 7.5f, centerY - 7.5f, 15, 15, 0);
                TARGET_DOT.draw(graphics, 0, 0, centerX - 0.6f, centerY - 0.6f, 1.2f, 1.2f, 0);
            }
        }
    }

    @SubscribeEvent
    public static void hideHotbar(RenderGuiLayerEvent.Pre event) {
        if ((event.getName().equals(VanillaGuiLayers.HOTBAR) || event.getName().equals(VanillaGuiLayers.SELECTED_ITEM_NAME))
                && current() != null) event.setCanceled(true);
    }

    private static void notifySwitch(String key, boolean enabled) {
        var old = notices.get(key);
        var text = Component.translatable("es_areo_sim.flight." + key + (enabled ? ".on" : ".off"));
        notices.put(key, new Notice(text, old == null ? hudTick : old.created, hudTick + 70));
    }

    private static void drawNotices(GuiGraphics graphics, float partial) {
        var minecraft = Minecraft.getInstance();
        if (active == null || minecraft.options.hideGui || notices.isEmpty()) return;
        int left = Math.round(graphics.guiWidth() * 0.27f);
        float bottom = graphics.guiHeight() * 0.90f;
        for (var notice : notices.sequencedValues().reversed()) {
            float enter = Math.clamp((hudTick + partial - notice.created) / 4, 0f, 1f);
            float fade = Math.clamp((notice.expires - hudTick - partial) / 10, 0f, 1f);
            int alpha = Math.round(255 * enter * fade);
            if (alpha > 3) graphics.drawString(minecraft.font, notice.text, left, Math.round(bottom + 10 * (1 - enter)),
                    (alpha << 24) | 0xffffff, true);
            bottom -= 12 * enter * fade;
        }
    }
}
