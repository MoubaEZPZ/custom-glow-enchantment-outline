package com.mouba.custom_glow_enchantment_outline.mixin;

import com.mouba.custom_glow_enchantment_outline.client.OutlineLatePass;
import net.minecraft.client.renderer.ItemInHandRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Brackets the first-person HAND phase so {@code OutlineLatePass} can tell hand draws apart from
 * world draws. Display contexts can't: Punchy re-renders the first-person arm+item through the
 * player model with THIRD_PERSON contexts, and with Iris shaders the hand phase runs BEFORE the
 * translucent-layer replay point -- so hand records used to be replayed into the world pass under
 * the WORLD projection (the hand renders under its own FOV-modified projection), painting a
 * displaced duplicate of the first-person view. Everything drawn between HEAD and RETURN of
 * {@code renderHandsWithItems} is a hand draw: never replayed, only depth-stamped later (see
 * {@code OutlineLatePass}) so shader water/clouds depth-fail behind the outline; without shaders
 * the stamp never runs (the hand draws after water and clouds anyway).
 * <p>
 * PRIORITY 500: Punchy injects into the SAME method at HEAD (that's where it renders its
 * first-person player model). Callbacks at the same injection point execute in APPLICATION
 * order -- the first-applied mixin's callback runs first (LOG-PROVEN 2026-07-18: with our
 * priority at 2000, the diagnostic showed Punchy's item record arriving BEFORE our "hand phase
 * BEGIN" every frame, under the hand projection). Lower priority = applied first = our HEAD flag
 * goes up before Punchy renders anything, so its draws route to the hand list instead of the
 * replay list (whose wrong-projection replay was the duplicated first-person view).
 */
@Mixin(value = ItemInHandRenderer.class, priority = 500)
public abstract class ItemInHandRendererMixin {

    @Inject(method = "renderHandsWithItems", at = @At("HEAD"))
    private void custom_glow_enchantment_outline$beginHandPhase(CallbackInfo ci) {
        OutlineLatePass.beginHandPhase();
    }

    @Inject(method = "renderHandsWithItems", at = @At("RETURN"))
    private void custom_glow_enchantment_outline$endHandPhase(CallbackInfo ci) {
        OutlineLatePass.endHandPhase();
    }
}
