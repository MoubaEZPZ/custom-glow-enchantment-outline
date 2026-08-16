package com.mouba.custom_glow_enchantment_outline.mixin;

import com.mouba.custom_glow_enchantment_outline.client.OutlineDeferred;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Runs the first-person outline paper-doll replay ({@link OutlineDeferred#finishHandAfterItem})
 * at the RETURN of {@code FeatureRenderDispatcher.renderAllFeatures} -- i.e. after the first-person
 * arm and the native held item have already drawn (Punchy submits its own hand geometry into this
 * same feature pass, so it has flushed too by this point). Drawing here instead of earlier lets the
 * replay reuse the exact same paper-doll redraw as third person: outline hull over the arm, then the
 * item (with its glint) redrawn fully in front of the outline.
 */
@Mixin(FeatureRenderDispatcher.class)
public abstract class FeatureRenderDispatcherMixin {

    @Inject(method = "renderAllFeatures", at = @At("RETURN"))
    private void custom_glow_enchantment_outline$afterFeatureFlush(
            SubmitNodeStorage submitNodeStorage, CallbackInfo ci) {
        OutlineDeferred.finishHandAfterItem();
    }
}
