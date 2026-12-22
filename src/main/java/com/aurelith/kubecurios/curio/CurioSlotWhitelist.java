package com.aurelith.kubecurios.curio;

import com.aurelith.kubecurios.KubeCurios;
import com.aurelith.kubecurios.MyCuriosUtils;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import top.theillusivec4.curios.api.CuriosSlotTypes;
import top.theillusivec4.curios.api.SlotContext;

public final class CurioSlotWhitelist {
    private static final Identifier VALIDATOR = Identifier.fromNamespaceAndPath(KubeCurios.MODID, "whitelist");
    private static final ConcurrentMap<String, Set<String>> ITEMS_BY_SLOT = new ConcurrentHashMap<>();

    private CurioSlotWhitelist() {}

    public static void registerPredicate() {
        CuriosSlotTypes.registerPredicate(VALIDATOR, CurioSlotWhitelist::test);
    }

    /** Gives an existing item access to a slot. Both IDs are resolved after startup. */
    public static void allow(CurioSlot slot, Identifier itemId) {
        allow(slot.id(), itemId);
    }

    public static void allow(String slot, Identifier itemId) {
        ITEMS_BY_SLOT.computeIfAbsent(slot, ignored -> ConcurrentHashMap.newKeySet()).add(itemId.toString());
    }

    private static boolean test(SlotContext context, ItemStack stack) {
        String itemId = MyCuriosUtils.itemId(stack);
        if (itemId == null) {
            return false;
        }
        String slotId = context.identifier();
        Set<String> allowed = ITEMS_BY_SLOT.get(slotId);
        if (allowed != null && allowed.contains(itemId)) {
            return true;
        }
        Set<String> universal = ITEMS_BY_SLOT.get(CurioSlot.CURIO);
        if (universal != null && universal.contains(itemId)) {
            return true;
        }
        if (CurioSlot.CURIO.equals(slotId)) {
            for (Set<String> items : ITEMS_BY_SLOT.values()) {
                if (items.contains(itemId)) {
                    return true;
                }
            }
        }
        return false;
    }

    public record Diagnostic(boolean warning, String message) {}

    public static List<Diagnostic> collectDiagnostics() {
        var diagnostics = new ArrayList<Diagnostic>();
        var slots = CuriosSlotTypes.getSlotTypes(false);
        var playerSlots = CuriosSlotTypes.getDefaultPlayerSlotTypes(false);
        for (var entry : new TreeMap<>(ITEMS_BY_SLOT).entrySet()) {
            String slotId = entry.getKey();
            var items = new TreeSet<>(entry.getValue());
            for (String itemId : items) {
                if (!BuiltInRegistries.ITEM.containsKey(Identifier.parse(itemId))) {
                    diagnostics.add(new Diagnostic(true,
                            "Curios whitelist item '" + itemId + "' is not registered for slot '" + slotId + "'"));
                }
            }

            var slot = slots.get(slotId);
            if (CurioSlot.CURIO.equals(slotId)) {
                boolean anyAssignedWhitelistSlot = slots.entrySet().stream()
                        .anyMatch(slotEntry -> slotEntry.getValue().getValidators().contains(VALIDATOR)
                                && isAssignedToAnyEntity(slotEntry.getKey(), playerSlots));
                boolean assigned = isAssignedToAnyEntity(slotId, playerSlots);
                if (!anyAssignedWhitelistSlot && !assigned) {
                    diagnostics.add(new Diagnostic(true,
                            "Curios slot '" + slotId + "' is not assigned to any entity (items: " + items + ")"));
                }
                continue;
            }
            if (slot == null) {
                diagnostics.add(new Diagnostic(true,
                        "Curios slot '" + slotId + "' is not defined (items: " + items + ")"));
                continue;
            }
            if (!slot.getValidators().contains(VALIDATOR)) {
                diagnostics.add(new Diagnostic(true,
                        "Curios slot '" + slotId + "' does not reference validator '" + VALIDATOR + "' (items: " + items + ")"));
            }
            if (!playerSlots.containsKey(slotId)) {
                if (isAssignedToOtherEntity(slotId)) {
                    diagnostics.add(new Diagnostic(false,
                            "Curios slot '" + slotId + "' is assigned to other entities only (items: " + items + ")"));
                } else {
                    diagnostics.add(new Diagnostic(true,
                            "Curios slot '" + slotId + "' is not assigned to any entity (items: " + items + ")"));
                }
            } else if (slot.getSize() == 0) {
                diagnostics.add(new Diagnostic(false,
                        "Curios slot '" + slotId + "' starts with zero slots for players (items: " + items + ")"));
            }
        }
        return List.copyOf(diagnostics);
    }

    private static boolean isAssignedToAnyEntity(String slotId, Map<String, ?> playerSlots) {
        return playerSlots.containsKey(slotId) || isAssignedToOtherEntity(slotId);
    }

    private static boolean isAssignedToOtherEntity(String slotId) {
        return BuiltInRegistries.ENTITY_TYPE.stream()
                .anyMatch(type -> CuriosSlotTypes.getDefaultEntitySlotTypes(type, false).containsKey(slotId));
    }

    public static void validate() {
        for (var diagnostic : collectDiagnostics()) {
            if (diagnostic.warning()) {
                KubeCurios.LOGGER.warn(diagnostic.message());
            } else {
                KubeCurios.LOGGER.info(diagnostic.message());
            }
        }
    }
}
