package com.aurelith.kubecurios.client;

import com.aurelith.kubecurios.KubeCurios;
import com.aurelith.kubecurios.combat.CurioFatalCooldown;
import com.aurelith.kubecurios.MyCuriosUtils;
import com.aurelith.kubecurios.curio.CurioBuilder;
import com.aurelith.kubecurios.curio.CurioEquipment;
import com.aurelith.kubecurios.curio.CurioWearTime;
import com.aurelith.kubecurios.visual.CurioTooltipContext;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;
import top.theillusivec4.curios.api.type.ICurioSlot;

@EventBusSubscriber(modid = KubeCurios.MODID, value = Dist.CLIENT)
public final class CurioTooltipInput {
    private static final Map<String, Optional<TooltipKey>> KEYS = new HashMap<>();
    private static final Map<String, CurioWearTime.DisplayTime> WEAR_TIMES = new HashMap<>();
    private static final Map<String, Long> FATAL_COOLDOWNS = new HashMap<>();
    private static long clientTick;
    private static final Set<Diagnostic> LOGGED = new HashSet<>();

    private record Diagnostic(String item, String exceptionType, String message) {}

    private CurioTooltipInput() {}

    @SubscribeEvent
    public static void registerPayload(RegisterClientPayloadHandlersEvent event) {
        event.register(CurioFatalCooldown.Sync.TYPE, (packet, context) -> {
            FATAL_COOLDOWNS.clear();
            for (var entry : packet.items()) FATAL_COOLDOWNS.put(entry.itemId(), clientTick + entry.remainingTicks());
        });
        event.register(CurioWearTime.Sync.TYPE, (packet, context) -> {
            WEAR_TIMES.clear();
            for (var entry : packet.items()) {
                WEAR_TIMES.put(entry.itemId(), new CurioWearTime.DisplayTime(
                        entry.itemId(), entry.baseTotalTicks(), entry.activeStartGameTime() < 0 ? -1L : clientTick));
            }
        });
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        WEAR_TIMES.clear();
        FATAL_COOLDOWNS.clear();
        clientTick = 0;
        LOGGED.clear();
        KEYS.clear();
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var client = Minecraft.getInstance();
        if (client.level != null && !client.isPaused() && client.level.tickRateManager().runsNormally()) {
            clientTick++;
            if (!FATAL_COOLDOWNS.isEmpty()) {
                FATAL_COOLDOWNS.values().removeIf(end -> end <= clientTick);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void append(ItemTooltipEvent event) {
        var client = Minecraft.getInstance();
        if (event.getEntity() == null || event.getEntity() != client.player
                || !(event.getItemStack().getItem() instanceof CurioBuilder.ScriptedCurioItem item)
                || (!item.hasDynamicTooltips() && item.heldTooltips().isEmpty())) {
            return;
        }
        var tooltip = event.getToolTip();
        var stack = event.getItemStack();
        String itemId = MyCuriosUtils.itemId(stack);
        CurioTooltipContext.State state = null;
        if (item.hasDynamicTooltips()) {
            var wear = WEAR_TIMES.get(itemId);
            long wearTicks = wear == null || client.level == null ? 0 : wear.ticksAt(clientTick);
            var activeSlot = resolveActiveSlot(client, stack, item);
            state = new CurioTooltipContext.State(stack, client.player, CurioEquipment.hasActiveItem(client.player, item),
                    CurioCooldownOverlay.remainingTicks(stack), CurioCooldownOverlay.durationTicks(stack), wearTicks,
                    event.getFlags().isAdvanced(), name -> isKeyDown(client, name),
                    (int) Math.min(Integer.MAX_VALUE, Math.max(0L, FATAL_COOLDOWNS.getOrDefault(itemId, 0L) - clientTick)),
                    activeSlot != null ? activeSlot.id() : null, activeSlot != null ? activeSlot.index() : -1);
            for (var callback : item.dynamicTooltips()) {
                runCallback(itemId, state, tooltip, callback);
            }
        }
        for (var section : item.heldTooltips()) {
            var key = KEYS.computeIfAbsent(section.key(), CurioTooltipInput::resolve).orElse(null);
            if (key == null) {
                continue;
            }
            if (client.isWindowActive() && key.isDown(client.getWindow())) {
                var callback = section.callback();
                if (callback == null) {
                    tooltip.addAll(section.lines());
                } else {
                    runCallback(itemId, state, tooltip, callback);
                }
            } else {
                tooltip.add(Component.translatable("kubecurios.tooltip.hold_key",
                        key.label().copy().withStyle(ChatFormatting.GOLD), section.title()).withStyle(ChatFormatting.GRAY));
            }
        }
    }

    private static @Nullable CurioEquipment.Slot resolveActiveSlot(Minecraft client, ItemStack stack,
                                                                   CurioBuilder.ScriptedCurioItem item) {
        var direct = CurioEquipment.findActiveStack(client.player, stack);
        if (direct != null) {
            return direct;
        }
        if (client.screen instanceof AbstractContainerScreen<?> screen) {
            var hovered = screen.getHoveredSlot();
            if (hovered != null && hovered.isActive() && hovered instanceof ICurioSlot curioSlot) {
                var ctx = curioSlot.getSlotContext();
                if (!ctx.cosmetic() && ctx.entity() == client.player && item.appliesTo(ctx.identifier())) {
                    var live = CurioEquipment.getActiveSlot(client.player, ctx.identifier(), ctx.index());
                    if (live != null && ItemStack.matches(live.stack(), stack)) {
                        return live;
                    }
                }
            }
        }
        return null;
    }

    private static void runCallback(String itemId, CurioTooltipContext.State state, List<Component> tooltip,
                                    Consumer<CurioTooltipContext> callback) {
        var lines = new ArrayList<>(tooltip);
        try {
            callback.accept(new CurioTooltipContext(state, lines));
            var result = List.copyOf(lines);
            tooltip.clear();
            tooltip.addAll(result);
        } catch (Exception ex) {
            var signature = new Diagnostic(itemId, ex.getClass().getName(), ex.getMessage());
            if (LOGGED.add(signature)) {
                KubeCurios.LOGGER.warn("Curio '{}' dynamic tooltip failed: {}", itemId, ex.toString());
            }
        }
    }

    private static boolean isKeyDown(Minecraft client, String name) {
        if (name == null || name.isBlank() || !client.isWindowActive()) {
            return false;
        }
        var key = KEYS.computeIfAbsent(name.strip().toLowerCase(Locale.ROOT), CurioTooltipInput::resolve).orElse(null);
        return key != null && key.isDown(client.getWindow());
    }

    private static Optional<TooltipKey> resolve(String name) {
        try {
            return Optional.of(switch (name) {
                case "shift" -> modifier("shift", GLFW.GLFW_KEY_LEFT_SHIFT, GLFW.GLFW_KEY_RIGHT_SHIFT);
                case "ctrl", "control" -> modifier("control", GLFW.GLFW_KEY_LEFT_CONTROL, GLFW.GLFW_KEY_RIGHT_CONTROL);
                case "alt" -> modifier("alt", GLFW.GLFW_KEY_LEFT_ALT, GLFW.GLFW_KEY_RIGHT_ALT);
                default -> parseKey(name);
            });
        } catch (IllegalArgumentException ex) {
            KubeCurios.LOGGER.warn("Unknown Curio tooltip key '{}'; skipping its sections", name);
            return Optional.empty();
        }
    }

    private static TooltipKey modifier(String name, int left, int right) {
        return new TooltipKey(InputConstants.Type.KEYSYM.getOrCreate(left), right,
                Component.translatable("kubecurios.tooltip.modifier." + name));
    }

    private static TooltipKey parseKey(String name) {
        String translationKey = name.startsWith("key.") ? name : "key.keyboard." + name;
        if (!translationKey.startsWith("key.keyboard.") && !translationKey.startsWith("key.mouse.")) {
            throw new IllegalArgumentException("Expected a keyboard key or mouse button");
        }
        var key = InputConstants.getKey(translationKey);
        int code = key.getValue();
        if (key.getType() == InputConstants.Type.MOUSE) {
            if (code >= GLFW.GLFW_MOUSE_BUTTON_1 && code <= GLFW.GLFW_MOUSE_BUTTON_LAST) {
                return new TooltipKey(key, GLFW.GLFW_KEY_UNKNOWN, key.getDisplayName());
            }
        } else if (code >= GLFW.GLFW_KEY_SPACE && code <= GLFW.GLFW_KEY_LAST) {
            return new TooltipKey(key, GLFW.GLFW_KEY_UNKNOWN, key.getDisplayName());
        }
        throw new IllegalArgumentException("Key is outside the supported input range");
    }

    private record TooltipKey(InputConstants.Key key, int alternateCode, Component label) {
        boolean isDown(Window window) {
            if (key.getType() == InputConstants.Type.MOUSE) {
                return GLFW.glfwGetMouseButton(window.handle(), key.getValue()) == GLFW.GLFW_PRESS;
            }
            return InputConstants.isKeyDown(window, key.getValue())
                    || (alternateCode != GLFW.GLFW_KEY_UNKNOWN && InputConstants.isKeyDown(window, alternateCode));
        }
    }
}
