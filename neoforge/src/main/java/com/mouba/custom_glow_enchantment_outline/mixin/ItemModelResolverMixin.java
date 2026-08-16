package com.mouba.custom_glow_enchantment_outline.mixin;

import com.mouba.custom_glow_enchantment_outline.duck.StackHolder;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Stashes the source {@link ItemStack} onto the {@link ItemStackRenderState} while it is being
 * prepared, so the later {@code submit} pass (which only carries the render state, not the stack)
 * can decide whether to outline it. See {@link StackHolder}.
 */
@Mixin(ItemModelResolver.class)
public abstract class ItemModelResolverMixin {

    @Inject(method = "updateForTopItem", at = @At("HEAD"))
    private void custom_glow_enchantment_outline$stashStack(
            ItemStackRenderState renderState, ItemStack stack, ItemDisplayContext displayContext,
            @Nullable Level level, @Nullable ItemOwner owner, int seed, CallbackInfo ci) {
        ((StackHolder) renderState).custom_glow_enchantment_outline$setStack(stack);
        // The only place the holder is known. ItemOwner is NOT a LivingEntity in 1.21.11 -- it is
        // a small interface a living entity merely exposes -- so comparing it to the local player
        // was always false and "only me" hid every outline, the player's own included.
        ((StackHolder) renderState).custom_glow_enchantment_outline$setHolder(
                owner == null ? null : owner.asLivingEntity());
    }
}
