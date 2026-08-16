package com.mouba.custom_glow_enchantment_outline.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mouba.custom_glow_enchantment_outline.client.CurrentItem;
import com.mouba.custom_glow_enchantment_outline.client.HeldItemHolder;
import com.mouba.custom_glow_enchantment_outline.duck.StackHolder;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Implements {@link StackHolder} on {@link ItemStackRenderState} (stashed stack field) and
 * brackets its {@code submit} with the {@link CurrentItem} thread-local so the nested
 * {@code SubmitNodeCollection.submitItem} calls can read the stack + display context.
 */
@Mixin(ItemStackRenderState.class)
public abstract class ItemStackRenderStateMixin implements StackHolder {

    @Shadow
    ItemDisplayContext displayContext;

    @Unique
    private ItemStack custom_glow_enchantment_outline$stack = ItemStack.EMPTY;

    @Override
    public void custom_glow_enchantment_outline$setStack(ItemStack stack) {
        this.custom_glow_enchantment_outline$stack = stack;
    }

    @Override
    public ItemStack custom_glow_enchantment_outline$getStack() {
        return this.custom_glow_enchantment_outline$stack;
    }

    @Unique
    private net.minecraft.world.entity.LivingEntity custom_glow_enchantment_outline$holder;

    @Override
    public void custom_glow_enchantment_outline$setHolder(net.minecraft.world.entity.LivingEntity holder) {
        this.custom_glow_enchantment_outline$holder = holder;
    }

    @Override
    public net.minecraft.world.entity.LivingEntity custom_glow_enchantment_outline$getHolder() {
        return this.custom_glow_enchantment_outline$holder;
    }

    /** Feed the mod's color into Minecraft's NATIVE glowing-outline: a non-zero outlineColor makes
     *  {@code ItemFeatureRenderer} render the item into the OutlineBufferSource -> clean opaque edge
     *  post-process (Iris-compatible). Gated by NATIVE_OUTLINE; outlineColor is the 3rd int arg. */
    @ModifyVariable(method = "submit", at = @At("HEAD"), ordinal = 2, argsOnly = true)
    private int custom_glow_enchantment_outline$outlineColor(int outlineColor) {
        if (com.mouba.custom_glow_enchantment_outline.client.OutlineRenderer.NATIVE_OUTLINE) {
            ItemStack stack = this.custom_glow_enchantment_outline$stack;
            if (!stack.isEmpty() && com.mouba.custom_glow_enchantment_outline.client.OutlineRenderer
                    .shouldOutline(stack, this.displayContext)) {
                return com.mouba.custom_glow_enchantment_outline.client.OutlineRenderer.outlineColorArgb(stack);
            }
        }
        return outlineColor;
    }

    @Inject(method = "submit", at = @At("HEAD"))
    private void custom_glow_enchantment_outline$beginSubmit(
            PoseStack poseStack, SubmitNodeCollector nodeCollector, int packedLight, int packedOverlay,
            int outlineColor, CallbackInfo ci) {
        CurrentItem.set(this.custom_glow_enchantment_outline$stack, this.displayContext, nodeCollector);
        HeldItemHolder.push(this.custom_glow_enchantment_outline$holder);
    }

    @Inject(method = "submit", at = @At("RETURN"))
    private void custom_glow_enchantment_outline$endSubmit(
            PoseStack poseStack, SubmitNodeCollector nodeCollector, int packedLight, int packedOverlay,
            int outlineColor, CallbackInfo ci) {
        CurrentItem.clear();
        HeldItemHolder.pop();
    }
}
