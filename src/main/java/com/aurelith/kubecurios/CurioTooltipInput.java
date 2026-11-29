package com.aurelith.kubecurios;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid = KubeCurios.MODID, value = Dist.CLIENT)
public final class CurioTooltipInput {
    private static final Map<String, Optional<TooltipKey>> KEYS = new HashMap<>();

    private CurioTooltipInput() {}

    @SubscribeEvent
    public static void append(ItemTooltipEvent event) {
        var client = Minecraft.getInstance();
        if (event.getEntity() == null || event.getEntity() != client.player
                || !(event.getItemStack().getItem() instanceof CurioBuilder.ScriptedCurioItem item)) {
            return;
        }
        var window = client.getWindow();
        for (var section : item.heldTooltips()) {
            var key = KEYS.computeIfAbsent(section.key(), CurioTooltipInput::resolve).orElse(null);
            if (key == null) {
                continue;
            }
            if (client.isWindowActive() && key.isDown(window)) {
                event.getToolTip().addAll(section.lines());
            } else {
                event.getToolTip().add(Component.translatable("kubecurios.tooltip.hold_key",
                        key.label().copy().withStyle(ChatFormatting.GOLD), section.title()).withStyle(ChatFormatting.GRAY));
            }
        }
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
