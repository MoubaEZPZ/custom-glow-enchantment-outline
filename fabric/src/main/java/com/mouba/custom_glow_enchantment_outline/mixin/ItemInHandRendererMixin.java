package com.mouba.custom_glow_enchantment_outline.mixin;

import com.mouba.custom_glow_enchantment_outline.client.CurrentItem;
import net.minecraft.client.renderer.ItemInHandRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Brackets the FIRST-PERSON hand pass so the outline hooks can tell it apart from the mid-world
 * third-person entity pass RELIABLY -- display context can't, because Punchy re-renders the
 * first-person arm+item with THIRD_PERSON contexts. Everything between HEAD and RETURN of
 * {@code renderHandsWithItems} (vanilla's arm/item AND Punchy's re-render) is first person:
 * submitted immediately (it renders after the whole world). Outside it, held items are the
 * third-person entity render, deferred to {@code OutlineDeferred}.
 */
// priority 500: Punchy injects into renderHandsWithItems too (that's where it renders its
// first-person model). Same-point callbacks run in APPLICATION order (first-applied first at
// HEAD), so a LOWER priority makes our HEAD flag go up BEFORE Punchy renders -- otherwise its
// items are seen with handPhase still false and get wrongly deferred (first person bugged).
@Mixin(value = ItemInHandRenderer.class, priority = 500)
public abstract class ItemInHandRendererMixin {

    @Inject(method = "renderHandsWithItems", at = @At("HEAD"))
    private void custom_glow_enchantment_outline$beginHandPhase(CallbackInfo ci) {
        CurrentItem.setHandPhase(true);
    }

    @Inject(method = "renderHandsWithItems", at = @At("RETURN"))
    private void custom_glow_enchantment_outline$endHandPhase(CallbackInfo ci) {
        // Under a shader pack, replay the first-person outline HERE: Iris renders the hand inside its
        // HAND_SOLID phase (which brackets this call), so at RETURN that phase is still active and the
        // custom hull actually renders. Vanilla first person submitted inline instead, so its hand
        // list is empty. Priority 500 keeps this ahead of Punchy's re-render.
        // Shader mode replays the complete outline + item. Vanilla usually submits inline, but
        // trident/shield still need their captured model repainted here, after the feature buffers
        // have been flushed, so they remain in front of the outline.
        com.mouba.custom_glow_enchantment_outline.client.OutlineDeferred.drawHandPending();
        CurrentItem.setHandPhase(false);
    }
}
