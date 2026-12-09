package com.aurelith.kubecurios.mixin.client;

import com.aurelith.kubecurios.client.CurioWheelIconOpacity;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.renderer.state.gui.BlitRenderState;
import net.minecraft.client.renderer.state.gui.pip.OversizedItemRenderState;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(PictureInPictureRenderer.class)
abstract class WheelIconOversizedMixin {
    @ModifyExpressionValue(method = "blitTexture",
            at = @At(value = "NEW", target = "net/minecraft/client/renderer/state/gui/BlitRenderState"))
    private BlitRenderState kubecurios$applyWheelIconOpacity(BlitRenderState blit, PictureInPictureRenderState state) {
        if (state instanceof OversizedItemRenderState item) {
            return CurioWheelIconOpacity.tint(blit, item.guiItemRenderState());
        }
        return blit;
    }
}
