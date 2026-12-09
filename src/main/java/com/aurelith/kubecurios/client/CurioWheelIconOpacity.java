package com.aurelith.kubecurios.client;

import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.BlitRenderState;
import net.minecraft.client.renderer.state.gui.GuiItemRenderState;
import net.minecraft.world.item.ItemStack;

/** Carries wheel icon opacity from GUI extraction to the vanilla item blit. */
public final class CurioWheelIconOpacity {
    private static final Map<GuiItemRenderState, Integer> OPACITY = new WeakHashMap<>();
    private static int extractingAlpha = 255;

    private CurioWheelIconOpacity() {}

    static void draw(GuiGraphicsExtractor graphics, ItemStack icon, float opacity) {
        int previous = extractingAlpha;
        extractingAlpha = Math.round(opacity * 255);
        try {
            graphics.item(icon, -8, -8);
        } finally {
            extractingAlpha = previous;
        }
    }

    public static GuiItemRenderState capture(GuiItemRenderState item) {
        if (extractingAlpha < 255) {
            OPACITY.put(item, extractingAlpha);
        }
        return item;
    }

    public static BlitRenderState tint(BlitRenderState blit, GuiItemRenderState item) {
        Integer alpha = OPACITY.remove(item);
        if (alpha == null) return blit;

        // The vanilla item blit uses premultiplied blending, so attenuate all four channels.
        int color = alpha * 0x01010101;
        return new BlitRenderState(blit.pipeline(), blit.textureSetup(), blit.pose(),
                blit.x0(), blit.y0(), blit.x1(), blit.y1(), blit.u0(), blit.u1(), blit.v0(), blit.v1(),
                color, blit.scissorArea(), blit.bounds());
    }
}
