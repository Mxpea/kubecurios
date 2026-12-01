package com.aurelith.kubecurios;

import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

public final class MyCuriosUtils {
    private MyCuriosUtils() {}

    /** Checks active functional slots only, not cosmetics. */
    public static boolean isEquipped(LivingEntity entity, CurioSlot slot) {
        return CurioEquipment.hasActive(entity, slot.id());
    }

    public static boolean setAggro(@Nullable LivingEntity mob, @Nullable LivingEntity target) {
        return CurioAggro.set(mob, target);
    }

    public static boolean clearAggro(@Nullable LivingEntity mob, @Nullable LivingEntity target) {
        return CurioAggro.clear(mob, target);
    }

    public static boolean setEntityGlow(ServerPlayer viewer, Entity target, int rgbColor, int durationTicks) {
        return CurioGlow.set(viewer, target, rgbColor, durationTicks, null);
    }

    public static boolean setEntityGlow(ServerPlayer viewer, Entity target, int rgbColor, int durationTicks, String sourceKey) {
        return CurioGlow.set(viewer, target, rgbColor, durationTicks, sourceKey);
    }

    public static boolean clearEntityGlow(ServerPlayer viewer, Entity target) {
        return CurioGlow.clear(viewer, target, null);
    }

    public static boolean clearEntityGlow(ServerPlayer viewer, Entity target, String sourceKey) {
        return CurioGlow.clear(viewer, target, sourceKey);
    }

    public static boolean clearAllEntityGlow(ServerPlayer viewer) {
        return CurioGlow.clearAll(viewer);
    }

    public static int spawnBeam(ServerLevel level, Vec3 start, Vec3 end, int color, float radius, int durationTicks) {
        return spawnBeam(level, start, end, color, radius, durationTicks, null);
    }

    public static int spawnBeam(ServerLevel level, Vec3 start, Vec3 end, int color, float radius, int durationTicks,
                                @Nullable Map<String, ?> options) {
        return CurioBeam.spawn(level, start, end, color, radius, durationTicks, options);
    }

    public static int spawnEntityBeam(Entity from, Entity to, int color, float radius, int durationTicks) {
        return spawnEntityBeam(from, to, color, radius, durationTicks, null);
    }

    public static int spawnEntityBeam(Entity from, Entity to, int color, float radius, int durationTicks,
                                      @Nullable Map<String, ?> options) {
        return CurioBeam.spawnEntities(from, to, color, radius, durationTicks, options);
    }

    /** Returns null for an empty stack or an unregistered item. */
    public static @Nullable String itemId(ItemStack stack) {
        if (stack.isEmpty()) {
            return null;
        }
        Identifier id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return id == null ? null : id.toString();
    }
}
