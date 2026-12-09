package com.aurelith.kubecurios.mixin.client;

import com.aurelith.kubecurios.client.CurioWheelIconOpacity;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.state.gui.BlitRenderState;
import net.minecraft.client.renderer.state.gui.GuiItemRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(GuiRenderer.class)
abstract class WheelIconAtlasMixin {
    @ModifyExpressionValue(method = "submitBlitFromItemAtlas",
            at = @At(value = "NEW", target = "net/minecraft/client/renderer/state/gui/BlitRenderState"))
    private BlitRenderState kubecurios$applyWheelIconOpacity(BlitRenderState blit, GuiItemRenderState item) {
        return CurioWheelIconOpacity.tint(blit, item);
    }
}
