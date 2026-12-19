package com.aurelith.kubecurios.visual;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** Shared read-only item snapshot for tooltip and slot providers. */
public final class CurioItemView {
    private final ItemStack stack;
    private final Player player;
    private final boolean equipped;
    private final int remaining;
    private final int duration;
    private final @Nullable String slot;
    private final int slotIndex;
    private CompoundTag customData;

    public CurioItemView(ItemStack stack, Player player, boolean equipped, int remaining, int duration) {
        this(stack, player, equipped, remaining, duration, null, -1);
    }

    public CurioItemView(ItemStack stack, Player player, boolean equipped, int remaining, int duration,
                         @Nullable String slot, int slotIndex) {
        this.stack = stack;
        this.player = player;
        this.equipped = equipped;
        this.remaining = remaining;
        this.duration = duration;
        this.slot = slot;
        this.slotIndex = slotIndex;
    }

    ItemStack stack() { return stack.copy(); }
    Player player() { return player; }
    boolean equipped() { return equipped; }
    boolean onCooldown() { return remaining > 0; }
    int cooldownTicks() { return remaining; }
    double cooldownProgress() { return duration <= 0 ? 0 : Math.clamp(remaining / (double) duration, 0.0, 1.0); }
    @Nullable String slot() { return slot; }
    int slotIndex() { return slotIndex; }

    CompoundTag data() {
        if (customData == null) {
            var component = stack.get(DataComponents.CUSTOM_DATA);
            customData = component == null ? new CompoundTag() : component.copyTag();
        }
        return customData;
    }
}
