package com.aurelith.kubecurios.visual;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** Read-only display state for an opted-in GUI item decoration. */
public final class CurioSlotContext {
    private final CurioItemView item;
    private final long clientTick;

    public CurioSlotContext(CurioItemView item, long clientTick) {
        this.item = item;
        this.clientTick = clientTick;
    }

    public ItemStack stack() { return item.stack(); }
    public Player player() { return item.player(); }
    public boolean equipped() { return item.equipped(); }
    public @Nullable String slot() { return item.slot(); }
    public int slotIndex() { return item.slotIndex(); }
    public boolean onCooldown() { return item.onCooldown(); }
    public int cooldownTicks() { return item.cooldownTicks(); }
    public double cooldownProgress() { return item.cooldownProgress(); }
    public long clientTick() { return clientTick; }
    public int getInt(String key, int fallback) { return item.data().getIntOr(key, fallback); }
    public double getDouble(String key, double fallback) { return item.data().getDoubleOr(key, fallback); }
    public String getString(String key, String fallback) { return item.data().getStringOr(key, fallback); }
    public boolean getBoolean(String key, boolean fallback) { return item.data().getBooleanOr(key, fallback); }
}
