package com.mouba.custom_glow_enchantment_outline.mixin;

import com.mouba.custom_glow_enchantment_outline.client.IrisCompat;
import com.mouba.custom_glow_enchantment_outline.client.OutlineLatePass;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fires the first-person hand depth stamp at the ONE correct point in Iris's shader pipeline.
 * Iris renders the solid hand (in {@code HandRenderer.renderSolid}) as: queue the hand item into
 * an unflushable batched buffer via {@code renderHandsWithItems}, then {@code endBatch()} (the
 * actual draw of the hand item's color), then {@code GameRenderer.resetProjectionMatrix(...)} to
 * restore the world projection. So at the HEAD of {@code resetProjectionMatrix}, the hand item
 * has just painted, the hand-pass depth target and hand projection are still active -- exactly
 * the window in which an outline depth stamp (a) lands in the depth buffer the deferred
 * fog/water/cloud composites read, so the first-person outline is treated as a near solid, and
 * (b) is safely AFTER the item's color, so the item never depth-fails against its own outline.
 * <p>
 * Gated by {@link IrisCompat#isShaderPackInUse()} (vanilla draws the hand after water/clouds with
 * a cleared depth buffer, so it needs no stamp) and by a non-empty pending list, so it stamps
 * exactly once per frame: {@code resetProjectionMatrix} is called many times, but the pending
 * hand outlines only exist between the hand render and this restore call, and the stamp clears
 * them.
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {

    @Inject(method = "resetProjectionMatrix", at = @At("HEAD"))
    private void custom_glow_enchantment_outline$stampHandDepth(CallbackInfo ci) {
        if (IrisCompat.isShaderPackInUse() && OutlineLatePass.hasPendingHandOutlines()) {
            OutlineLatePass.stampHandDepthNow();
        }
    }
}
