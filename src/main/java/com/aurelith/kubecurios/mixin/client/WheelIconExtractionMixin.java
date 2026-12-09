package com.aurelith.kubecurios.mixin.client;

import com.aurelith.kubecurios.client.CurioWheelIconOpacity;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiItemRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(GuiGraphicsExtractor.class)
abstract class WheelIconExtractionMixin {
    @ModifyExpressionValue(method = "item(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;III)V",
            at = @At(value = "NEW", target = "net/minecraft/client/renderer/state/gui/GuiItemRenderState"))
    private GuiItemRenderState kubecurios$captureWheelIconOpacity(GuiItemRenderState item) {
        return CurioWheelIconOpacity.capture(item);
    }
}
