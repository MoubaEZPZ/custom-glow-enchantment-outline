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
        // Replay the first-person outline HERE, UNCONDITIONALLY (like 26.1.2). Under a shader, Iris'
        // HAND_SOLID phase brackets this call so the custom hull renders; under vanilla it's replayed
        // after Punchy's arm so the outline+item resolve by normal depth (item IN the hand, outline
        // around it). Calling it every RETURN also drains HAND_PENDING each pass -- gating it on shader
        // let deferred vanilla entries pile up until a shader frame flushed them = BufferBuilder overflow.
        com.mouba.custom_glow_enchantment_outline.client.OutlineDeferred.drawHandPending();
        CurrentItem.setHandPhase(false);
    }
}
