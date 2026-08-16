package com.mouba.custom_glow_enchantment_outline.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mouba.custom_glow_enchantment_outline.client.OutlineLatePass;
import com.mouba.custom_glow_enchantment_outline.client.OutlineRenderer;
import com.mouba.custom_glow_enchantment_outline.client.OutlineSilhouette;
import com.mouba.custom_glow_enchantment_outline.client.ShieldOutline;
import com.mouba.custom_glow_enchantment_outline.client.TridentOutline;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.client.ForgeHooksClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * Sole geometry-submission hook for the mod: {@link ItemRenderer#render} is the single
 * convergence point for ALL held-item rendering, first- and third-person alike (both
 * {@code renderStatic} overloads delegate here too, but those pass GUI/ground/fixed display
 * contexts, excluded by {@link OutlineRenderer#shouldOutline}).
 * <p>
 * This is a faithful revert to the pipeline of the user-validated working build: outline drawn
 * at the TAIL of {@code render()}, at a re-derived pose (same camera transform + centering
 * translate vanilla itself used, re-applied via {@link ForgeHooksClient#handleCameraTransforms}),
 * submitted through the caller's own {@code bufferSource} (the vanilla Immediate) -- its shared
 * fallback buffer flushes before every fixed buffer, so the item's own quads always draw after
 * the outline and repaint straight over it wherever they overlap on screen.
 * <p>
 * The sprite is deliberately read from a real {@link BakedQuad} rather than
 * {@code BakedModel#getParticleIcon()}: for third-person rendering specifically,
 * {@code getParticleIcon()} was confirmed (via logging) to return a fully-opaque sprite
 * unrelated to the item's real texture.
 */
@Mixin(ItemRenderer.class)
public abstract class ItemRendererMixin {

    private static final String RENDER_DESC =
            "render(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/client/renderer/block/model/ItemTransforms$TransformType;"
                    + "ZLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;"
                    + "IILnet/minecraft/client/resources/model/BakedModel;)V";

    private static final String RENDER_BY_ITEM_TARGET =
            "Lnet/minecraft/client/renderer/BlockEntityWithoutLevelRenderer;renderByItem("
                    + "Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/client/renderer/block/model/ItemTransforms$TransformType;"
                    + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V";

    /** Forces the enchanted held item itself to render full-bright, as if permanently lit
     *  (matching the reference packs' {@code light_emission: 15}). {@code combinedLight} is the
     *  first int parameter (ordinal 0; ordinal 1 is {@code combinedOverlay}). */
    @ModifyVariable(method = RENDER_DESC, at = @At("HEAD"), ordinal = 0, argsOnly = true)
    private int custom_glow_enchantment_outline$fullBright(
            int combinedLight, ItemStack itemStack, ItemTransforms.TransformType displayContext) {
        return OutlineRenderer.shouldOutline(itemStack, displayContext) ? LightTexture.FULL_BRIGHT : combinedLight;
    }

    @Inject(method = RENDER_DESC, at = @At("TAIL"))
    private void custom_glow_enchantment_outline$drawHull(
            ItemStack itemStack, ItemTransforms.TransformType displayContext, boolean leftHand, PoseStack poseStack,
            MultiBufferSource bufferSource, int combinedLight, int combinedOverlay, BakedModel model,
            CallbackInfo ci) {
        // Iris shadow pass: every entity (including the local player and held item) re-renders
        // from the sun's point of view with sun-space matrices -- no outline there, and
        // recording those poses would replay displaced ghosts into the main pass.
        if (com.mouba.custom_glow_enchantment_outline.client.IrisCompat.isShadowPass()
                || !OutlineRenderer.shouldOutline(itemStack, displayContext)) {
            return;
        }
        poseStack.pushPose();
        BakedModel transformedModel = ForgeHooksClient.handleCameraTransforms(poseStack, model, displayContext, leftHand);
        poseStack.translate(-0.5F, -0.5F, -0.5F);
        // The pose vanilla handed to renderModelLists -- what the late pass needs to re-render
        // the item at bit-identical depth. Copied BEFORE the /16 outline-space scale below.
        com.mojang.math.Matrix4f itemPose = new com.mojang.math.Matrix4f(poseStack.last().pose());
        // OutlineSilhouette emits geometry in JSON-model space (0..16); baked vertices are in
        // block space (0..1) -- FaceBakery divides by 16 at bake time.
        poseStack.scale(1.0F / 16.0F, 1.0F / 16.0F, 1.0F / 16.0F);

        TextureAtlasSprite sprite = findSprite(transformedModel);
        if (sprite != null) {
            List<OutlineSilhouette.Quad> quads =
                    OutlineSilhouette.build(sprite, OutlineRenderer.thicknessPixels(itemStack));
            OutlineRenderer.submitOutline(bufferSource, poseStack.last(), itemStack, quads);
            // Unconditional: OutlineLatePass routes by hand phase / display context itself.
            OutlineLatePass.recordModel(new com.mojang.math.Matrix4f(poseStack.last().pose()), quads,
                    itemStack, transformedModel, itemPose, displayContext, combinedLight, combinedOverlay);
        }

        poseStack.popPose();
    }

    /** Trident and shield (custom-renderer items): fires just before vanilla hands off to
     *  {@code BlockEntityWithoutLevelRenderer}, with the live pose; we pre-apply the same Y/Z
     *  flip the renderer itself will (it applies {@code scale(1,-1,-1)} to both models), plus
     *  the /16 model-pixel scale {@code ModelPart} bakes into its own vertices. Injecting BEFORE
     *  also makes the outline flush before the model's own (shared, non-fixed) render type,
     *  keeping the item painted over the outline. */
    @Inject(method = RENDER_DESC, at = @At(value = "INVOKE", target = RENDER_BY_ITEM_TARGET))
    private void custom_glow_enchantment_outline$drawCustomRendererHull(
            ItemStack itemStack, ItemTransforms.TransformType displayContext, boolean leftHand, PoseStack poseStack,
            MultiBufferSource bufferSource, int combinedLight, int combinedOverlay, BakedModel model,
            CallbackInfo ci) {
        boolean trident = itemStack.is(Items.TRIDENT);
        boolean shield = itemStack.is(Items.SHIELD);
        if ((!trident && !shield)
                || com.mouba.custom_glow_enchantment_outline.client.IrisCompat.isShadowPass()
                || !OutlineRenderer.shouldOutline(itemStack, displayContext)) {
            return;
        }
        // The exact pose renderByItem is about to receive -- what the late pass needs to
        // re-render the item at bit-identical depth.
        com.mojang.math.Matrix4f itemPose = new com.mojang.math.Matrix4f(poseStack.last().pose());
        poseStack.pushPose();
        poseStack.scale(1.0F, -1.0F, -1.0F);
        poseStack.scale(1.0F / 16.0F, 1.0F / 16.0F, 1.0F / 16.0F);
        List<OutlineSilhouette.Quad> quads = trident
                ? TridentOutline.build(OutlineRenderer.thicknessPixels(itemStack))
                : ShieldOutline.build(OutlineRenderer.thicknessPixels(itemStack));
        OutlineRenderer.submitOutline(bufferSource, poseStack.last(), itemStack, quads);
        OutlineLatePass.recordCustom(new com.mojang.math.Matrix4f(poseStack.last().pose()), quads,
                itemStack, itemPose, displayContext, combinedLight, combinedOverlay);
        poseStack.popPose();
    }

    /** The sprite actually used to render this model's first real quad. Returns null if the
     *  model has no quads at all (nothing to trace an outline around anyway). */
    private static TextureAtlasSprite findSprite(BakedModel model) {
        RandomSource random = RandomSource.create();
        List<BakedQuad> quads = model.getQuads(null, null, random);
        if (!quads.isEmpty()) {
            return quads.get(0).getSprite();
        }
        for (Direction direction : Direction.values()) {
            quads = model.getQuads(null, direction, random);
            if (!quads.isEmpty()) {
                return quads.get(0).getSprite();
            }
        }
        return null;
    }
}
