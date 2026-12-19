package com.aurelith.kubecurios.client;

import com.aurelith.kubecurios.KubeCurios;
import com.aurelith.kubecurios.curio.CurioBuilder.ScriptedCurioItem;
import com.aurelith.kubecurios.curio.CurioEquipment;
import com.aurelith.kubecurios.script.CurioActiveSkill;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import org.jetbrains.annotations.Nullable;

@EventBusSubscriber(modid = KubeCurios.MODID, value = Dist.CLIENT)
public final class CurioSkillWheel {
    private static final int FADE_MS = 150;
    private static final double CHOICE_SPACING = Math.PI / 5;
    private static final int[] ACCENT_COLORS = {0xA8D8FF, 0xFFC785, 0xD6B4FF, 0x9CE6CD};
    private static final Component ALL_LABEL = Component.translatable("kubecurios.skill_wheel.all");
    private static final Component HINT = Component.translatable("kubecurios.skill_wheel.hint");
    private static List<Choice> choices = List.of();
    private static @Nullable Identifier selected;
    private static int cursor;
    private static long openedAt;

    private CurioSkillWheel() {}

    private record Choice(@Nullable Identifier item, ItemStack icon, Component label) {}

    @SubscribeEvent
    public static void register(RegisterGuiLayersEvent event) {
        event.registerBelow(VanillaGuiLayers.CHAT, Identifier.fromNamespaceAndPath(KubeCurios.MODID, "skill_wheel"),
                CurioSkillWheel::render);
    }

    static void open() {
        var client = Minecraft.getInstance();
        var connection = client.getConnection();
        if (!canSelect(client) || connection == null || !connection.hasChannel(CurioActiveSkill.ActivateSelected.TYPE)) {
            return;
        }
        refresh(client, selected);
        openedAt = Util.getMillis();
    }

    static void confirm() {
        if (isOpen() && canSelect(Minecraft.getInstance())) {
            selected = choices.get(cursor).item();
        }
        choices = List.of();
    }

    static boolean isOpen() {
        return !choices.isEmpty();
    }

    static @Nullable Identifier selected() {
        return selected;
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        if (!isOpen()) return;
        var client = Minecraft.getInstance();
        if (canSelect(client)) {
            refresh(client, choices.get(cursor).item());
        } else {
            choices = List.of();
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        choices = List.of();
        selected = null;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onScroll(InputEvent.MouseScrollingEvent event) {
        if (!isOpen() || !canSelect(Minecraft.getInstance())) return;
        int scroll = event.getAccumulatedScrollY();
        if (scroll == 0) return;
        cursor = Math.floorMod((long) cursor - scroll, choices.size());
        event.setCanceled(true);
    }

    private static boolean canSelect(Minecraft client) {
        return client.screen == null && client.getOverlay() == null && client.isWindowActive() && !client.options.hideGui
                && client.player != null && client.player.isAlive() && !client.player.isSpectator();
    }

    private static void refresh(Minecraft client, @Nullable Identifier preview) {
        var equipped = new TreeMap<>(CurioEquipment.snapshotByItem(client.player, item -> item.activeSkill() != null));
        var next = new ArrayList<Choice>(equipped.size() + 1);
        next.add(new Choice(null, Items.NETHER_STAR.getDefaultInstance(), ALL_LABEL));
        int index = 0;
        for (var entry : equipped.entrySet()) {
            var id = Identifier.parse(entry.getKey());
            var stack = entry.getValue().source().stack();
            if (id.equals(preview)) index = next.size();
            next.add(new Choice(id, stack, stack.getHoverName()));
        }
        choices = next;
        cursor = index;
    }

    private static void render(GuiGraphicsExtractor graphics, DeltaTracker delta) {
        var client = Minecraft.getInstance();
        if (!isOpen() || !canSelect(client)) return;
        float fade = Math.clamp((Util.getMillis() - openedAt) / (float) FADE_MS, 0, 1);
        if (fade < 0.04F) return;
        int center = graphics.guiWidth() / 2;
        int base = graphics.guiHeight() - 51;
        int radius = Math.min(120, Math.min(center - 18, base - 22));
        if (radius < 42) return;

        // Fit the arc above the hotbar, leaving its center free for the selected name.
        float rise = radius * 0.68F;
        int count = Math.min(choices.size(), radius >= 104 ? 5 : radius >= 69 ? 3 : 1);
        int first = -(count - 1) / 2;
        int last = count / 2;
        drawTrack(graphics, center, base, radius, rise, first, last, fade);

        Choice current = choices.get(cursor);
        int top = Math.round(base - rise);
        drawFocus(graphics, center, top, accentColor(current), fade);
        for (int offset = first; offset <= last; offset++) {
            double angle = offset * CHOICE_SPACING;
            int x = Math.round(center + (float) Math.sin(angle) * radius);
            int y = Math.round(base - (float) Math.cos(angle) * rise);
            Choice choice = choices.get(Math.floorMod(cursor + offset, choices.size()));
            drawIcon(graphics, choice.icon(), x, y, offset == 0, fade);
        }

        var font = client.font;
        var label = Language.getInstance().getVisualOrder(font.substrByWidth(current.label(), 2 * radius));
        graphics.text(font, label, center - font.width(label) / 2, top + 27,
                argb(0xF2F5FC, 255, fade), true);

        var pose = graphics.pose();
        pose.pushMatrix();
        try {
            pose.translate(center, base - 7);
            pose.scale(0.75F);
            graphics.text(font, HINT, -font.width(HINT) / 2, 0, argb(0xB5BBC7, 210, fade), true);
        } finally {
            pose.popMatrix();
        }
    }

    private static void drawTrack(GuiGraphicsExtractor graphics, int center, int base, int radius, float rise,
                                  int first, int last, float fade) {
        if (first == last) return;
        double start = (first - 0.26) * CHOICE_SPACING;
        double end = (last + 0.26) * CHOICE_SPACING;
        int segments = (last - first + 1) * 8;
        float x = center + (float) Math.sin(start) * radius;
        float y = base - (float) Math.cos(start) * rise;
        for (int index = 1; index <= segments; index++) {
            double angle = start + (end - start) * index / segments;
            float nextX = center + (float) Math.sin(angle) * radius;
            float nextY = base - (float) Math.cos(angle) * rise;
            float taper = (float) Math.sin(Math.PI * (index - 0.5) / segments);
            drawSegment(graphics, x, y, nextX, nextY, 1, argb(0xACC5DE, 92, fade * taper));
            x = nextX;
            y = nextY;
        }
    }

    private static void drawFocus(GuiGraphicsExtractor graphics, int x, int y, int color, float fade) {
        int size = 19;
        drawDiamond(graphics, x, y, size, 5, argb(color, 22, fade));
        drawDiamond(graphics, x, y, size, 3, argb(color, 44, fade));
        drawDiamond(graphics, x, y, size, 1, argb(color, 222, fade));
    }

    private static void drawDiamond(GuiGraphicsExtractor graphics, int x, int y, int size, int width, int color) {
        drawSegment(graphics, x, y - size, x + size, y, width, color);
        drawSegment(graphics, x + size, y, x, y + size, width, color);
        drawSegment(graphics, x, y + size, x - size, y, width, color);
        drawSegment(graphics, x - size, y, x, y - size, width, color);
    }

    private static void drawSegment(GuiGraphicsExtractor graphics, float x, float y, float endX, float endY,
                                    int width, int color) {
        var pose = graphics.pose();
        pose.pushMatrix();
        try {
            pose.translate(x, y);
            pose.rotate((float) Math.atan2(endY - y, endX - x));
            pose.scale((float) Math.hypot(endX - x, endY - y), 1);
            graphics.fill(0, -(width / 2), 1, width - width / 2, color);
        } finally {
            pose.popMatrix();
        }
    }

    private static int accentColor(Choice choice) {
        if (choice.icon().getItem() instanceof ScriptedCurioItem item && item.slotVisual() != null) {
            var glow = item.slotVisual().glow();
            if (glow != null) return glow.color();
        }
        if (choice.item() == null) return ACCENT_COLORS[1];
        return ACCENT_COLORS[Math.floorMod(choice.item().hashCode(), ACCENT_COLORS.length)];
    }

    private static void drawIcon(GuiGraphicsExtractor graphics, ItemStack icon, int x, int y,
                                 boolean selected, float fade) {
        var pose = graphics.pose();
        pose.pushMatrix();
        try {
            pose.translate(x, y);
            pose.scale(selected ? 1.3F : 0.85F);
            CurioWheelIconOpacity.draw(graphics, icon, fade * (selected ? 1F : 0.6F));
        } finally {
            pose.popMatrix();
        }
    }

    private static int argb(int rgb, int alpha, float fade) {
        return (Math.round(alpha * fade) << 24) | (rgb & 0xFFFFFF);
    }
}
