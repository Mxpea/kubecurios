package com.aurelith.kubecurios.client;

import com.aurelith.kubecurios.KubeCurios;
import com.aurelith.kubecurios.curio.CurioBuilder;
import com.aurelith.kubecurios.curio.CurioEquipment;
import com.aurelith.kubecurios.visual.CurioHudConfig;
import java.util.List;
import java.util.TreeMap;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import org.jetbrains.annotations.Nullable;

@EventBusSubscriber(modid = KubeCurios.MODID, value = Dist.CLIENT)
public final class CurioBattleHud {
    private static final int ICON = 16;
    private static final int STEP = 20;
    private static final int MARGIN = 8;
    private static @Nullable LocalPlayer owner;
    private static List<ItemStack> icons = List.of();

    private CurioBattleHud() {}

    @SubscribeEvent
    public static void register(RegisterGuiLayersEvent event) {
        event.registerBelow(VanillaGuiLayers.CHAT, Identifier.fromNamespaceAndPath(KubeCurios.MODID, "battle_hud"),
                CurioBattleHud::render);
    }

    @SubscribeEvent
    public static void update(ClientTickEvent.Post event) {
        var client = Minecraft.getInstance();
        owner = client.player;
        if (owner == null || !owner.isAlive() || owner.isSpectator() || !CurioHudConfig.enabled()) {
            icons = List.of();
            return;
        }
        // Use the same active-slot selection and per-item deduplication as the active skill.
        var equipped = CurioEquipment.snapshotByItem(owner, CurioBuilder.ScriptedCurioItem::showsOnHud);
        icons = new TreeMap<>(equipped).values().stream().map(entry -> entry.source().stack()).toList();
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        owner = null;
        icons = List.of();
    }

    private static void render(GuiGraphicsExtractor graphics, DeltaTracker delta) {
        var client = Minecraft.getInstance();
        if (icons.isEmpty() || owner != client.player || client.screen != null || client.options.hideGui
                || !CurioHudConfig.enabled()) {
            return;
        }

        var corner = CurioHudConfig.corner();
        boolean right = corner == CurioHudConfig.Corner.TOP_RIGHT || corner == CurioHudConfig.Corner.BOTTOM_RIGHT;
        boolean bottom = corner == CurioHudConfig.Corner.BOTTOM_LEFT || corner == CurioHudConfig.Corner.BOTTOM_RIGHT;
        int width = graphics.guiWidth();
        int height = graphics.guiHeight();
        int columns = Math.max(0, (width - 2 * MARGIN + STEP - ICON) / STEP);
        int rows = Math.max(0, (height - 2 * MARGIN + STEP - ICON) / STEP);
        for (int i = 0, count = Math.min(icons.size(), columns * rows); i < count; i++) {
            var stack = icons.get(i);
            if (stack.isEmpty()) continue;
            int dx = i % columns * STEP;
            int dy = i / columns * STEP;
            int x = right ? width - MARGIN - ICON - dx : MARGIN + dx;
            int y = bottom ? height - MARGIN - ICON - dy : MARGIN + dy;
            graphics.fill(x - 1, y - 1, x + ICON + 1, y + ICON + 1, 0x66000000);
            graphics.item(stack, x, y);
            // Draw the same cooldown mask and registered slot decorations as an inventory icon.
            graphics.itemDecorations(client.font, stack, x, y);
        }
    }
}
