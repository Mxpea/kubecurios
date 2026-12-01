package com.aurelith.kubecurios;

import java.util.List;
import java.util.function.Predicate;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** Display state captured for one tooltip, with a mutable list of output lines. */
public final class CurioTooltipContext {
    record State(ItemStack stack, Player player, boolean equipped, int cooldownTicks, int cooldownDuration,
                 long wearTicks, boolean advanced, Predicate<String> keyDown) {}

    private final State state;
    private final List<Component> lines;
    private CompoundTag customData;

    CurioTooltipContext(State state, List<Component> lines) {
        this.state = state;
        this.lines = lines;
    }

    public void line(Component text) {
        lines.add(text);
    }

    public void line(String text) {
        line(Component.literal(text));
    }

    public void blank() {
        line(Component.empty());
    }

    public void stat(String label, Object value) {
        stat(label, value, "white");
    }

    public void stat(String label, Object value, String color) {
        var formatting = color == null ? null : ChatFormatting.getByName(color);
        if (formatting == null || !formatting.isColor()) {
            formatting = ChatFormatting.WHITE;
        }
        var text = value instanceof Component component ? component.copy() : Component.literal(formatValue(value));
        line(label(label).append(text.withStyle(formatting)));
    }

    private static String formatValue(Object value) {
        String text = String.valueOf(value);
        if ((value instanceof Double || value instanceof Float) && text.endsWith(".0")) {
            return text.substring(0, text.length() - 2);
        }
        return text;
    }

    public void bar(String label, double current, double max, int segments) {
        double progress = max > 0 && Double.isFinite(max) && !Double.isNaN(current)
                ? Math.clamp(current / max, 0.0, 1.0) : 0.0;
        int size = Math.clamp(segments, 1, 64);
        int filled = (int) Math.round(progress * size);
        line(label(label)
                .append(Component.literal("■".repeat(filled)).withStyle(ChatFormatting.GREEN))
                .append(Component.literal("■".repeat(size - filled)).withStyle(ChatFormatting.DARK_GRAY))
                .append(Component.literal(" " + Math.round(progress * 100) + "%").withStyle(ChatFormatting.GRAY)));
    }

    private static MutableComponent label(String label) {
        return Component.empty().append(Component.literal(label + ": ").withStyle(ChatFormatting.GRAY));
    }

    public List<Component> lines() { return lines; }
    public ItemStack stack() { return state.stack().copy(); }
    public Player player() { return state.player(); }
    public boolean equipped() { return state.equipped(); }

    public int getInt(String key, int fallback) { return data().getIntOr(key, fallback); }
    public double getDouble(String key, double fallback) { return data().getDoubleOr(key, fallback); }
    public String getString(String key, String fallback) { return data().getStringOr(key, fallback); }
    public boolean getBoolean(String key, boolean fallback) { return data().getBooleanOr(key, fallback); }

    private CompoundTag data() {
        if (customData == null) {
            var component = state.stack().get(DataComponents.CUSTOM_DATA);
            customData = component == null ? new CompoundTag() : component.copyTag();
        }
        return customData;
    }

    public boolean onCooldown() { return cooldownTicks() > 0; }
    public int cooldownTicks() { return state.cooldownTicks(); }
    public double cooldownSeconds() { return cooldownTicks() / 20.0; }

    public double cooldownProgress() {
        return state.cooldownDuration() <= 0 ? 0.0 : Math.clamp(cooldownTicks() / (double) state.cooldownDuration(), 0.0, 1.0);
    }

    public long wearTicks() { return state.wearTicks(); }
    public long wearSeconds() { return wearTicks() / 20; }
    public boolean shift() { return isKeyDown("shift"); }
    public boolean ctrl() { return isKeyDown("ctrl"); }
    public boolean alt() { return isKeyDown("alt"); }
    public boolean advanced() { return state.advanced(); }
    public boolean isKeyDown(String keyName) { return keyName != null && state.keyDown().test(keyName); }
}
