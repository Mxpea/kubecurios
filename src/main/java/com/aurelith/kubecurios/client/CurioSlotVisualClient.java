package com.aurelith.kubecurios.client;

import com.aurelith.kubecurios.KubeCurios;
import com.aurelith.kubecurios.MyCuriosUtils;
import com.aurelith.kubecurios.curio.CurioBuilder;
import com.aurelith.kubecurios.curio.CurioEquipment;
import com.aurelith.kubecurios.visual.CurioItemView;
import com.aurelith.kubecurios.visual.CurioSlotContext;
import dev.latvian.mods.rhino.Wrapper;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterItemDecorationsEvent;
import org.jetbrains.annotations.Nullable;
import top.theillusivec4.curios.api.type.ICurioSlot;

@EventBusSubscriber(modid = KubeCurios.MODID, value = Dist.CLIENT)
public final class CurioSlotVisualClient {
    private static final Set<Diagnostic> LOGGED = new HashSet<>();
    private static long clientTick;

    private CurioSlotVisualClient() {}

    private record Diagnostic(String item, String provider, String exception, @Nullable String message) {}

    @SubscribeEvent
    public static void register(RegisterItemDecorationsEvent event) {
        for (var item : BuiltInRegistries.ITEM) {
            if (item instanceof CurioBuilder.ScriptedCurioItem curio && curio.slotVisual() != null) {
                event.register(curio, CurioSlotVisualClient::render);
            }
        }
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        if (Minecraft.getInstance().player != null) clientTick++;
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        LOGGED.clear();
        clientTick = 0;
    }

    private static boolean render(GuiGraphicsExtractor graphics, Font font, ItemStack stack, int x, int y) {
        if (!(stack.getItem() instanceof CurioBuilder.ScriptedCurioItem item)) return false;
        var visual = item.slotVisual();
        var client = Minecraft.getInstance();
        var player = client.player;
        if (visual == null || player == null) return false;

        int remaining = CurioCooldownOverlay.remainingTicks(stack);
        var glow = visual.glow();
        if (glow != null && (glow.mode() != CurioBuilder.GlowMode.READY || (item.activeSkill() != null && remaining == 0))) {
            double time = Math.floorMod(clientTick, 50L) + client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
            double strength = glow.mode() == CurioBuilder.GlowMode.SOLID ? 0.66 : 0.66 + 0.26 * Math.sin(time * Math.TAU / 50);
            drawGlow(graphics, x, y, glow.color(), strength);
        }

        if (visual.badge() != null || visual.bar() != null) {
            var activeSlot = resolveActiveSlot(client, graphics, stack, x, y, item);
            var context = new CurioSlotContext(new CurioItemView(stack, player, CurioEquipment.hasActiveItem(player, item),
                    remaining, CurioCooldownOverlay.durationTicks(stack),
                    activeSlot != null ? activeSlot.id() : null, activeSlot != null ? activeSlot.index() : -1), clientTick);
            String id = MyCuriosUtils.itemId(stack);
            var badge = visual.badge();
            if (badge != null && read(id, "slotBadge", ctx -> badgeText(badge.provider().apply(ctx)), context) instanceof String text
                    && !text.isBlank()) {
                drawBadge(graphics, font, x, y, text, badge.color());
            }
            var bar = visual.bar();
            if (bar != null && read(id, "slotBar", bar.provider(), context) instanceof Number number) {
                double progress = number.doubleValue();
                if (progress >= 0) drawBar(graphics, x, y + (stack.isBarVisible() ? 10 : 13), Math.min(progress, 1), bar.color());
            }
        }
        return false;
    }

    private static @Nullable CurioEquipment.Slot resolveActiveSlot(Minecraft client, GuiGraphicsExtractor graphics,
                                                                   ItemStack stack, int x, int y,
                                                                   CurioBuilder.ScriptedCurioItem item) {
        var direct = CurioEquipment.findActiveStack(client.player, stack);
        if (direct != null) {
            return direct;
        }
        if (client.screen instanceof AbstractContainerScreen<?> screen && stack != screen.getMenu().getCarried()) {
            var pose = graphics.pose();
            if (Math.abs(pose.m20() - screen.getLeftPos()) < 0.5F && Math.abs(pose.m21() - screen.getTopPos()) < 0.5F) {
                for (var menuSlot : screen.getMenu().slots) {
                    if (menuSlot.isActive() && menuSlot.x == x && menuSlot.y == y && menuSlot instanceof ICurioSlot curioSlot) {
                        var ctx = curioSlot.getSlotContext();
                        if (!ctx.cosmetic() && ctx.entity() == client.player && item.appliesTo(ctx.identifier())) {
                            var live = CurioEquipment.getActiveSlot(client.player, ctx.identifier(), ctx.index());
                            if (live != null && ItemStack.matches(live.stack(), stack)) {
                                return live;
                            }
                        }
                    }
                }
            }
        }
        return null;
    }

    private static @Nullable Object read(String itemId, String name, Function<CurioSlotContext, ?> provider, CurioSlotContext context) {
        try {
            return Wrapper.unwrapped(provider.apply(context));
        } catch (Exception ex) {
            var signature = new Diagnostic(itemId, name, ex.getClass().getName(), ex.getMessage());
            if (LOGGED.size() < 256 && LOGGED.add(signature)) {
                KubeCurios.LOGGER.warn("Curio '{}' {} failed: {}", itemId, name, ex.toString());
            }
            return null;
        }
    }

    private static String badgeText(@Nullable Object value) {
        return switch (Wrapper.unwrapped(value)) {
            case Number number when number.doubleValue() == 0 -> "";
            case Double number when number == Math.rint(number) && Math.abs(number) < 1e9 -> Long.toString(number.longValue());
            case Number number -> number.toString();
            case Component component -> component.getString();
            case CharSequence text -> text.toString();
            case null, default -> "";
        };
    }

    private static void drawGlow(GuiGraphicsExtractor graphics, int x, int y, int color, double strength) {
        int edge = argb(color, (int) (110 * strength));
        int soft = argb(color, (int) (38 * strength));
        graphics.fillGradient(x, y, x + 16, y + 2, edge, soft);
        graphics.fillGradient(x, y + 14, x + 16, y + 16, soft, edge);
        graphics.fill(x, y + 2, x + 1, y + 14, soft);
        graphics.fill(x + 15, y + 2, x + 16, y + 14, soft);
    }

    private static void drawBadge(GuiGraphicsExtractor graphics, Font font, int x, int y, String text, int color) {
        String shortText = font.plainSubstrByWidth(text, 22);
        if (shortText.isEmpty()) return;
        var pose = graphics.pose();
        pose.pushMatrix();
        try {
            pose.translate(x + 15, y + 1);
            pose.scale(0.60F);
            graphics.text(font, shortText, -font.width(shortText), 0, argb(color, 255), true);
        } finally {
            pose.popMatrix();
        }
    }

    private static void drawBar(GuiGraphicsExtractor graphics, int x, int y, double progress, int color) {
        int width = (int) Math.round(12 * progress);
        graphics.fill(x + 1, y, x + 15, y + 3, 0xDA000000);
        graphics.fill(x + 2, y + 1, x + 14, y + 2, 0xFF303030);
        if (width > 0) graphics.fill(x + 2, y + 1, x + 2 + width, y + 2, argb(color, 255));
    }

    private static int argb(int rgb, int alpha) {
        return (alpha << 24) | (rgb & 0xFFFFFF);
    }
}
