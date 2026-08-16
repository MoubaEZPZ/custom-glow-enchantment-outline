package com.mouba.custom_glow_enchantment_outline.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mouba.custom_glow_enchantment_outline.client.CurrentItem;
import com.mouba.custom_glow_enchantment_outline.client.OutlineRenderer;
import com.mouba.custom_glow_enchantment_outline.client.OutlineSilhouette;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollection;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.util.LightCoordsUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * The single geometry hook for the 1.21.11 submit-node pipeline: every paper-doll item's baked
 * quads are submitted here (held, dropped, GUI...). When the current item (read from
 * {@link CurrentItem}, set by {@code ItemStackRenderStateMixin}) is a held enchanted item, the
 * outline silhouette is traced from the item's own sprite and submitted through
 * {@code submitCustomGeometry} on the same collector -- so it collects and renders alongside the
 * item. Trident/shield (the {@code specialRenderer} branch) don't come through here; handled
 * separately later.
 */
@Mixin(SubmitNodeCollection.class)
public abstract class SubmitNodeCollectionMixin {

    @org.spongepowered.asm.mixin.Shadow
    @org.spongepowered.asm.mixin.Final
    private SubmitNodeStorage submitNodeStorage;

    /** Fullbright the item itself when it has an outline, so it glows in the dark (like the outline
     *  does). Covers first person AND third-person mid-world (the paper-doll render). packedLight is
     *  the first int arg of submitItem. */
    @ModifyVariable(method = "submitItem", at = @At("HEAD"), ordinal = 0, argsOnly = true)
    private int custom_glow_enchantment_outline$fullbright(int packedLight) {
        ItemStack stack = CurrentItem.stack();
        if (!stack.isEmpty() && OutlineRenderer.shouldOutline(stack, CurrentItem.context())) {
            return LightCoordsUtil.FULL_BRIGHT;
        }
        return packedLight;
    }

    @Inject(method = "submitItem", at = @At("HEAD"))
    private void custom_glow_enchantment_outline$outline(
            PoseStack poseStack, ItemDisplayContext displayContext, int packedLight, int packedOverlay,
            int outlineColor, int[] tintLayers, List<BakedQuad> quads,
            ItemStackRenderState.FoilType foilType, CallbackInfo ci) {
        ItemStack stack = CurrentItem.stack();
        if (stack.isEmpty() || quads.isEmpty()
                || !OutlineRenderer.shouldOutline(stack, CurrentItem.context())) {
            return;
        }
        if (OutlineRenderer.NATIVE_OUTLINE) {
            return; // native glowing-outline handles it (see ItemStackRenderStateMixin)
        }
        TextureAtlasSprite sprite = quads.get(0).materialInfo().sprite();
        List<OutlineSilhouette.Quad> outlineQuads =
                OutlineSilhouette.build(sprite.contents(), OutlineRenderer.thicknessPixels(stack));
        if (CurrentItem.handPhase()) {
            // First person renders after the whole world -> submit immediately at order(-1) (vanilla)
            // or, under a shader pack, capture for the hand replay (at renderHandsWithItems RETURN,
            // where Iris' HAND_SOLID phase is still active). Inline-submitting the custom hull under
            // a shader would flush it at Iris phase NONE -> invisible.
            if (com.mouba.custom_glow_enchantment_outline.client.IrisCompat.isShaderPackInUse()) {
                com.mouba.custom_glow_enchantment_outline.client.OutlineDeferred.captureHand(
                        poseStack, stack, outlineQuads, quads, tintLayers, packedLight, packedOverlay,
                        foilType);
            } else {
                OutlineRenderer.submitOutline(this.submitNodeStorage.order(-1), poseStack, stack, outlineQuads);
            }
        } else {
            // Third person renders mid-world -> defer outline AND the item's own quads; the item is
            // redrawn over the outline so it stays in front. Replayed at AfterWeather (vanilla) or at
            // the translucent-terrain HEAD (shader), before water so the final depth stamp protects it.
            com.mouba.custom_glow_enchantment_outline.client.OutlineDeferred.capture(
                    poseStack, stack, outlineQuads, quads, tintLayers, packedLight, packedOverlay,
                    foilType);
        }
    }
}
