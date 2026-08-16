package com.mouba.custom_glow_enchantment_outline.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Fabric bridge for the two vanilla ItemRenderer members Forge exposes through patches. */
@Mixin(ItemRenderer.class)
public interface ItemRendererAccessor {

    @Accessor("blockEntityRenderer")
    BlockEntityWithoutLevelRenderer customGlow$getBlockEntityRenderer();

    @Invoker("renderModelLists")
    void customGlow$renderModelLists(BakedModel model, ItemStack stack, int light, int overlay,
            PoseStack poseStack, VertexConsumer consumer);
}
