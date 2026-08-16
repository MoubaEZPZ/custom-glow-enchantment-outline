package com.mouba.custom_glow_enchantment_outline.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mouba.custom_glow_enchantment_outline.client.DisplayScale;
import net.minecraft.client.resources.model.cuboid.ItemTransform;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Catches the item's display scale on its way past.
 * <p>
 * The rim is authored in model space and vanilla then scales the whole item by its display
 * transform -- 0.85 for a tool, 0.55 for a plain item, 0.375 for a block -- so an uncompensated rim
 * comes out visibly thinner on some items than on others. In 1.21.1 the transform could simply be
 * read off the model at submission time; from 1.21.9 the render state no longer carries it, and
 * this is the one place it is still an object rather than an already-multiplied matrix.
 */
@Mixin(ItemTransform.class)
public abstract class ItemTransformMixin {

    @Inject(method = "apply", at = @At("HEAD"))
    private void custom_glow_enchantment_outline$captureScale(
            boolean leftHand, PoseStack.Pose pose, CallbackInfo ci) {
        DisplayScale.set(((ItemTransform) (Object) this).scale());
    }
}
