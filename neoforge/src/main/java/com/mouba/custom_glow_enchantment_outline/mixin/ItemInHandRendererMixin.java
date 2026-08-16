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
 * {@code submitHandsWithItems} (vanilla's arm/item AND Punchy's re-render) is first person:
 * submitted immediately (it renders after the whole world). Outside it, held items are the
 * third-person entity render, deferred to {@code OutlineDeferred}.
 */
// priority 500: Punchy injects into submitHandsWithItems too (that's where it renders its
// first-person model). Same-point callbacks run in APPLICATION order (first-applied first at
// HEAD), so a LOWER priority makes our HEAD flag go up BEFORE Punchy renders -- otherwise its
// items are seen with handPhase still false and get wrongly deferred (first person bugged).
@Mixin(value = ItemInHandRenderer.class, priority = 500)
public abstract class ItemInHandRendererMixin {

    @Inject(method = "submitHandsWithItems", at = @At("HEAD"))
    private void custom_glow_enchantment_outline$beginHandPhase(CallbackInfo ci) {
        CurrentItem.setHandPhase(true);
    }

    @Inject(method = "submitHandsWithItems", at = @At("RETURN"))
    private void custom_glow_enchantment_outline$endHandPhase(CallbackInfo ci) {
        // Color geometry was submitted into the same hand storage at order(-1); the actual item is
        // order(0). The dispatcher flush immediately after this method resolves their order.
        CurrentItem.setHandPhase(false);
    }
}
