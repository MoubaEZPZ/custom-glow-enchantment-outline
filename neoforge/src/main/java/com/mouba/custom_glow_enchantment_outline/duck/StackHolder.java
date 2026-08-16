package com.mouba.custom_glow_enchantment_outline.duck;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/**
 * Duck interface mixed into {@code ItemStackRenderState} so the mod can stash the source
 * {@link ItemStack} on it. The 1.21.11 item pipeline splits "prepare" ({@code ItemModelResolver
 * .updateForTopItem}, which HAS the stack) from "render" ({@code ItemStackRenderState.submit},
 * which does not) -- the render state is the object that survives both, so it carries the stack
 * across.
 */
public interface StackHolder {

    void custom_glow_enchantment_outline$setStack(ItemStack stack);

    ItemStack custom_glow_enchantment_outline$getStack();

    /** The holder, for the "only me" display mode. Carried the same way and for the same reason as
     *  the stack: the submit path never learns whose item it is drawing. */
    void custom_glow_enchantment_outline$setHolder(LivingEntity holder);

    LivingEntity custom_glow_enchantment_outline$getHolder();
}
