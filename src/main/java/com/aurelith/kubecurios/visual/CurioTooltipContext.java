package com.aurelith.kubecurios.visual;

import java.util.List;
import java.util.function.Predicate;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** Display state captured for one tooltip, with a mutable list of output lines. */
public final class CurioTooltipContext {
    public record State(ItemStack stack, Player player, boolean equipped, int cooldownTicks, int cooldownDuration,
                 long wearTicks, boolean advanced, Predicate<String> keyDown, int fatalCooldownTicks,
                 @Nullable String slot, int slotIndex) {
        public State(ItemStack stack, Player player, boolean equipped, int cooldownTicks, int cooldownDuration,
                     long wearTicks, boolean advanced, Predicate<String> keyDown) {
            this(stack, player, equipped, cooldownTicks, cooldownDuration, wearTicks, advanced, keyDown, 0, null, -1);
        }

        public State(ItemStack stack, Player player, boolean equipped, int cooldownTicks, int cooldownDuration,
                     long wearTicks, boolean advanced, Predicate<String> keyDown, int fatalCooldownTicks) {
            this(stack, player, equipped, cooldownTicks, cooldownDuration, wearTicks, advanced, keyDown,
                    fatalCooldownTicks, null, -1);
        }
    }

    private final State state;
    private final List<Component> lines;
    private final CurioItemView item;

    public CurioTooltipContext(State state, List<Component> lines) {
        this.state = state;
        this.lines = lines;
        this.item = new CurioItemView(state.stack(), state.player(), state.equipped(),
                state.cooldownTicks(), state.cooldownDuration(), state.slot(), state.slotIndex());
    }

    public void line(@Nullable Component text) {
        if (text != null) {
            lines.add(text);
        }
    }

    public void line(@Nullable String text) {
        if (text != null) {
            line(Component.literal(text));
        }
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

    private static MutableComponent label(@Nullable String label) {
        return Component.empty().append(Component.literal((label == null ? "" : label) + ": ").withStyle(ChatFormatting.GRAY));
    }

    public List<Component> lines() { return lines; }
    public ItemStack stack() { return item.stack(); }
    public Player player() { return item.player(); }
    public boolean equipped() { return item.equipped(); }
    public @Nullable String slot() { return item.slot(); }
    public int slotIndex() { return item.slotIndex(); }

    public int getInt(String key, int fallback) { return item.data().getIntOr(key, fallback); }
    public double getDouble(String key, double fallback) { return item.data().getDoubleOr(key, fallback); }
    public String getString(String key, String fallback) { return item.data().getStringOr(key, fallback); }
    public boolean getBoolean(String key, boolean fallback) { return item.data().getBooleanOr(key, fallback); }

    public boolean onCooldown() { return item.onCooldown(); }
    public int cooldownTicks() { return item.cooldownTicks(); }
    public double cooldownSeconds() { return cooldownTicks() / 20.0; }

    public double cooldownProgress() { return item.cooldownProgress(); }

    public int fatalDamageCooldownTicks() { return state.fatalCooldownTicks(); }
    public double fatalDamageCooldownSeconds() { return fatalDamageCooldownTicks() / 20.0; }
    public boolean onFatalDamageCooldown() { return fatalDamageCooldownTicks() > 0; }

    public long wearTicks() { return state.wearTicks(); }
    public long wearSeconds() { return wearTicks() / 20; }
    public boolean shift() { return isKeyDown("shift"); }
    public boolean ctrl() { return isKeyDown("ctrl"); }
    public boolean alt() { return isKeyDown("alt"); }
    public boolean advanced() { return state.advanced(); }
    public boolean isKeyDown(String keyName) { return keyName != null && state.keyDown().test(keyName); }
}
