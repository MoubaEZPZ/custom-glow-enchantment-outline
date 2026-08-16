package com.mouba.custom_glow_enchantment_outline.client;

import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/**
 * Thread-local bridge from {@code ItemStackRenderState.submit} (which knows the stashed
 * {@link ItemStack} + {@link ItemDisplayContext}) down to {@code SubmitNodeCollection.submitItem}
 * (which has the model-space pose + baked quads but not the stack). {@code submit} brackets its
 * layers' {@code submitItem} calls, so the value set at the start of {@code submit} is exactly
 * what's current when each {@code submitItem} runs. Render thread only.
 */
public final class CurrentItem {

    private static ItemStack stack = ItemStack.EMPTY;
    private static ItemDisplayContext context = ItemDisplayContext.NONE;
    /** True while {@code ItemInHandRenderer.renderHandsWithItems} runs -- the FIRST-PERSON hand
     *  pass. Reliable where display context is not: Punchy re-renders the first-person arm+item
     *  with THIRD_PERSON display contexts, so context.firstPerson() misclassifies it. */
    private static boolean handPhase;

    private CurrentItem() {
    }

    public static void setHandPhase(boolean value) {
        handPhase = value;
    }

    public static boolean handPhase() {
        return handPhase;
    }

    public static void set(ItemStack s, ItemDisplayContext c) {
        stack = s;
        context = c;
    }

    public static void clear() {
        stack = ItemStack.EMPTY;
        context = ItemDisplayContext.NONE;
    }

    public static ItemStack stack() {
        return stack;
    }

    public static ItemDisplayContext context() {
        return context;
    }
}
