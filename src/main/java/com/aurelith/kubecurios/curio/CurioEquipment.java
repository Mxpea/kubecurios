package com.aurelith.kubecurios.curio;

import com.aurelith.kubecurios.MyCuriosUtils;
import com.aurelith.kubecurios.combat.CurioCombatEffects;
import com.aurelith.kubecurios.script.CurioScriptRuntime;
import com.aurelith.kubecurios.script.CurioScripts;
import dev.latvian.mods.rhino.Wrapper;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.CuriosCapability;
import top.theillusivec4.curios.api.SlotContext;
import top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler;

public final class CurioEquipment {
    public record Key(String itemId, @Nullable String slotScope) implements Comparable<Key> {
        @Override
        public int compareTo(Key other) {
            int byItem = itemId.compareTo(other.itemId);
            if (byItem != 0) {
                return byItem;
            }
            if (slotScope == null) {
                return other.slotScope == null ? 0 : -1;
            }
            return other.slotScope == null ? 1 : slotScope.compareTo(other.slotScope);
        }
    }

    public record EquippedSlot(String slot, int index, String itemId, ItemStack stack) {
        public EquippedSlot {
            stack = stack.copy();
        }

        @Override
        public ItemStack stack() {
            return stack.copy();
        }
    }

    public record Slot(String id, int index, ItemStack stack) {
        public boolean comesBefore(Slot other) {
            int order = id.compareTo(other.id);
            return order < 0 || (order == 0 && index < other.index);
        }

        public void damage(LivingEntity wearer, int amount) {
            if (!(wearer.level() instanceof ServerLevel level) || wearer.isRemoved() || !stack.isDamageableItem()) {
                return;
            }
            var handler = currentHandler(wearer);
            if (handler == null) {
                return;
            }
            var stacks = handler.getStacks();
            var renders = handler.getRenders();
            var context = new SlotContext(id, wearer, index, false, index < renders.size() && renders.get(index));
            // Limit the addition without bypassing vanilla's durability enchantment processing.
            stack.hurtAndBreak(Math.min(amount, Integer.MAX_VALUE - stack.getDamageValue()), level, wearer,
                    item -> CuriosApi.broadcastCurioBreakEvent(context));
            if (stack.isEmpty() && index < stacks.getSlots() && stacks.getStackInSlot(index) == stack) {
                stacks.setStackInSlot(index, ItemStack.EMPTY);
            }
        }

        public boolean clear(LivingEntity wearer) {
            if (!(wearer.level() instanceof ServerLevel level) || !level.getServer().isSameThread() || wearer.isRemoved()) {
                return false;
            }
            var handler = currentHandler(wearer);
            if (handler == null) {
                return false;
            }
            handler.getStacks().setStackInSlot(index, ItemStack.EMPTY);
            return true;
        }

        public boolean replace(LivingEntity wearer, ItemStack replacement) {
            if (replacement == null || replacement.isEmpty()
                    || !(wearer.level() instanceof ServerLevel level) || !level.getServer().isSameThread()
                    || wearer.isRemoved()) {
                return false;
            }
            var handler = currentHandler(wearer);
            if (handler == null) {
                return false;
            }
            int count = Math.min(replacement.getCount(), Math.max(1, replacement.getMaxStackSize()));
            handler.getStacks().setStackInSlot(index, replacement.copyWithCount(count));
            return true;
        }

        public boolean isCurrent(LivingEntity wearer) {
            return currentHandler(wearer) != null;
        }

        private @Nullable ICurioStacksHandler currentHandler(LivingEntity wearer) {
            var inventory = wearer.getCapability(CuriosCapability.INVENTORY);
            var handler = inventory == null ? null : inventory.getCurios().get(id);
            if (handler == null || stack.isEmpty()) {
                return null;
            }
            var stacks = handler.getStacks();
            return index < stacks.getSlots() && stacks.getStackInSlot(index) == stack && inventory.isSlotActive(id, index)
                    ? handler : null;
        }
    }

    public record Equipped(Slot source, CurioBuilder.ScriptedCurioItem item) {
        public @Nullable CurioCombatEffects combatEffects() { return item.combatEffects(); }
        public @Nullable CurioScripts.Definition script() { return item.script(); }
        public @Nullable String slotScope() { return item.distinctBySlot() ? source.id() : null; }
    }

    public static boolean hasActive(LivingEntity entity, String slot) {
        return anyActive(entity, slot, source -> true);
    }

    public static boolean hasActiveItem(LivingEntity entity, CurioBuilder.ScriptedCurioItem item) {
        return anyActive(entity, null, source -> source.stack.getItem() == item && item.appliesTo(source.id));
    }

    public static boolean ignoresProactiveTargeting(LivingEntity wearer, Mob observer) {
        return anyActive(wearer, null, source -> source.stack.getItem() instanceof CurioBuilder.ScriptedCurioItem item
                && item.appliesTo(source.id) && item.aggroRules().ignored().stream().anyMatch(filter -> filter.matches(observer)));
    }

    public static @Nullable Equipped provocationSource(LivingEntity wearer) {
        Equipped best = null;
        double bestRadius = 0;
        for (var curio : snapshot(wearer, item -> item.aggroRules().provokeRadius() > 0).values()) {
            double radius = curio.item.aggroRules().provokeRadius();
            if (best == null || radius > bestRadius || (radius == bestRadius && curio.source.comesBefore(best.source))) {
                best = curio;
                bestRadius = radius;
            }
        }
        return best;
    }

    public static int countOtherEquipped(LivingEntity entity, Slot excluded, Identifier id) {
        var tag = TagKey.create(Registries.ITEM, id);
        int[] count = {0};
        anyActive(entity, null, slot -> {
            if (!(slot.id.equals(excluded.id) && slot.index == excluded.index) && slot.stack.is(tag)) {
                count[0]++;
            }
            return false;
        });
        return count[0];
    }

    private static boolean anyActive(@Nullable LivingEntity entity, @Nullable String slotFilter, Predicate<Slot> test) {
        if (entity == null) {
            return false;
        }
        var inventory = entity.getCapability(CuriosCapability.INVENTORY);
        if (inventory == null) {
            return false;
        }
        for (var entry : inventory.getCurios().entrySet()) {
            String slot = entry.getKey();
            if (slotFilter != null && !slot.equals(slotFilter)) {
                continue;
            }
            var stacks = entry.getValue().getStacks();
            for (int index = 0; index < stacks.getSlots(); index++) {
                var stack = stacks.getStackInSlot(index);
                if (!stack.isEmpty() && inventory.isSlotActive(slot, index) && test.test(new Slot(slot, index, stack))) {
                    return true;
                }
            }
        }
        return false;
    }

    public static @Nullable Slot findActiveStack(@Nullable LivingEntity entity, @Nullable ItemStack stack) {
        if (entity == null || stack == null || stack.isEmpty()) {
            return null;
        }
        var inventory = entity.getCapability(CuriosCapability.INVENTORY);
        if (inventory == null) {
            return null;
        }
        for (var entry : inventory.getCurios().entrySet()) {
            String slot = entry.getKey();
            var stacks = entry.getValue().getStacks();
            for (int index = 0; index < stacks.getSlots(); index++) {
                var current = stacks.getStackInSlot(index);
                if (current == stack && inventory.isSlotActive(slot, index)
                        && (!(stack.getItem() instanceof CurioBuilder.ScriptedCurioItem curio) || curio.appliesTo(slot))) {
                    return new Slot(slot, index, current);
                }
            }
        }
        return null;
    }

    public static @Nullable Slot getActiveSlot(@Nullable LivingEntity entity, @Nullable String slotId, int index) {
        if (entity == null || slotId == null || index < 0) {
            return null;
        }
        var inventory = entity.getCapability(CuriosCapability.INVENTORY);
        var handler = inventory == null ? null : inventory.getCurios().get(slotId);
        if (handler == null) {
            return null;
        }
        var stacks = handler.getStacks();
        if (index >= stacks.getSlots() || !inventory.isSlotActive(slotId, index)) {
            return null;
        }
        var stack = stacks.getStackInSlot(index);
        return stack.isEmpty() ? null : new Slot(slotId, index, stack);
    }

    public static List<EquippedSlot> findEquipped(@Nullable LivingEntity entity, @Nullable String itemId) {
        if (entity == null || itemId == null) {
            return List.of();
        }
        var parsed = Identifier.tryParse(itemId);
        if (parsed == null) {
            return List.of();
        }
        String target = parsed.toString();
        var matches = new ArrayList<Slot>();
        anyActive(entity, null, slot -> {
            if (target.equals(MyCuriosUtils.itemId(slot.stack))) {
                matches.add(slot);
            }
            return false;
        });
        matches.sort(Comparator.comparing(Slot::id).thenComparingInt(Slot::index));
        var result = new ArrayList<EquippedSlot>(matches.size());
        for (var slot : matches) {
            result.add(new EquippedSlot(slot.id, slot.index, target, slot.stack));
        }
        return List.copyOf(result);
    }

    public static ItemStack getSlotItem(LivingEntity entity, String slotId, int index) {
        var slot = getActiveSlot(entity, slotId, index);
        return slot == null ? ItemStack.EMPTY : slot.stack.copy();
    }

    public static @Nullable ItemStack resolveReplacement(@Nullable Object value) {
        return switch (Wrapper.unwrapped(value)) {
            case ItemStack stack -> stack.isEmpty() ? null : stack;
            case Identifier id -> createItemStack(id.toString());
            case CharSequence text -> createItemStack(text.toString());
            case null, default -> null;
        };
    }

    public static @Nullable ItemStack createItemStack(@Nullable String itemId) {
        if (itemId == null) {
            return null;
        }
        var id = Identifier.tryParse(itemId);
        if (id == null || !BuiltInRegistries.ITEM.containsKey(id)) {
            return null;
        }
        var item = BuiltInRegistries.ITEM.getValue(id);
        return item == Items.AIR ? null : new ItemStack(item);
    }

    public static @Nullable Key scopeKeyFor(Slot slot) {
        if (slot.stack.getItem() instanceof CurioBuilder.ScriptedCurioItem item && item.appliesTo(slot.id)) {
            var id = MyCuriosUtils.itemId(slot.stack);
            if (id != null) {
                return new Key(id, item.distinctBySlot() ? slot.id : null);
            }
        }
        return null;
    }

    public static boolean clearSlot(@Nullable LivingEntity entity, @Nullable String slotId, int index) {
        if (entity == null || slotId == null || index < 0
                || !(entity.level() instanceof ServerLevel level) || !level.getServer().isSameThread() || entity.isRemoved()) {
            return false;
        }
        var slot = getActiveSlot(entity, slotId, index);
        if (slot == null) {
            return false;
        }
        var previousKey = scopeKeyFor(slot);
        if (!slot.clear(entity)) {
            return false;
        }
        if (previousKey != null) {
            CurioScriptRuntime.cleanupRemovedModifiers(entity, previousKey);
        }
        return true;
    }

    public static boolean replaceSlot(@Nullable LivingEntity entity, @Nullable String slotId, int index,
                                      @Nullable ItemStack replacement) {
        if (entity == null || replacement == null || replacement.isEmpty() || slotId == null || index < 0
                || !(entity.level() instanceof ServerLevel level) || !level.getServer().isSameThread()
                || entity.isRemoved()) {
            return false;
        }
        var inventory = entity.getCapability(CuriosCapability.INVENTORY);
        var handler = inventory == null ? null : inventory.getCurios().get(slotId);
        if (handler == null) {
            return false;
        }
        var stacks = handler.getStacks();
        if (index >= stacks.getSlots() || !inventory.isSlotActive(slotId, index)) {
            return false;
        }
        var previous = stacks.getStackInSlot(index);
        var previousKey = previous.isEmpty() ? null : scopeKeyFor(new Slot(slotId, index, previous));
        int count = Math.min(replacement.getCount(), Math.max(1, replacement.getMaxStackSize()));
        stacks.setStackInSlot(index, replacement.copyWithCount(count));
        if (previousKey != null) {
            CurioScriptRuntime.cleanupRemovedModifiers(entity, previousKey);
        }
        return true;
    }

    public static Map<Key, Equipped> snapshot(LivingEntity wearer) {
        return snapshot(wearer, CurioBuilder.ScriptedCurioItem::hasCombatEffects);
    }

    public static Map<Key, Equipped> snapshot(LivingEntity wearer, Predicate<CurioBuilder.ScriptedCurioItem> filter) {
        var items = new LinkedHashMap<Key, Equipped>();
        anyActive(wearer, null, slot -> {
            if (slot.stack.getItem() instanceof CurioBuilder.ScriptedCurioItem item && item.appliesTo(slot.id)
                    && filter.test(item)) {
                var id = MyCuriosUtils.itemId(slot.stack);
                if (id != null) {
                    var key = new Key(id, item.distinctBySlot() ? slot.id : null);
                    // Replacement does not change the traversal order used by built-in effects.
                    items.merge(key, new Equipped(slot, item), (first, next) ->
                            next.source.comesBefore(first.source) ? next : first);
                }
            }
            return false;
        });
        return items;
    }

    public static Map<String, Equipped> snapshotByItem(LivingEntity wearer, Predicate<CurioBuilder.ScriptedCurioItem> filter) {
        var items = new LinkedHashMap<String, Equipped>();
        anyActive(wearer, null, slot -> {
            if (slot.stack.getItem() instanceof CurioBuilder.ScriptedCurioItem item && item.appliesTo(slot.id)
                    && filter.test(item)) {
                var id = MyCuriosUtils.itemId(slot.stack);
                if (id != null) {
                    items.merge(id, new Equipped(slot, item), (first, next) ->
                            next.source.comesBefore(first.source) ? next : first);
                }
            }
            return false;
        });
        return items;
    }
}
