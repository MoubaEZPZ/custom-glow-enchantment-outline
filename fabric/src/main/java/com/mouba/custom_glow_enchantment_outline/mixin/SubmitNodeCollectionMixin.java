package com.mouba.custom_glow_enchantment_outline.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mouba.custom_glow_enchantment_outline.client.CurrentItem;
import com.mouba.custom_glow_enchantment_outline.client.Hull;
import com.mouba.custom_glow_enchantment_outline.client.ModelOutline;
import com.mouba.custom_glow_enchantment_outline.client.HandReplay;
import com.mouba.custom_glow_enchantment_outline.client.OutlineRenderer;
import com.mouba.custom_glow_enchantment_outline.client.OutlineSilhouette;
import net.minecraft.client.renderer.SubmitNodeCollection;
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

    /** Fullbright the item itself when it has an outline, so it glows in the dark (like the outline
     *  does). Covers first person AND third-person mid-world (the paper-doll render). packedLight is
     *  the first int arg of submitItem. */
    @ModifyVariable(method = "submitItem", at = @At("HEAD"), ordinal = 0, argsOnly = true)
    private int custom_glow_enchantment_outline$fullbright(int packedLight) {
        ItemStack stack = CurrentItem.stack();
        if (HandReplay.isReplaying()) {
            return packedLight;
        }
        if (!stack.isEmpty() && OutlineRenderer.shouldOutline(stack, CurrentItem.context())) {
            return LightCoordsUtil.FULL_BRIGHT;
        }
        return packedLight;
    }

    @Inject(method = "submitItem", at = @At("HEAD"), cancellable = true)
    private void custom_glow_enchantment_outline$outline(
            PoseStack poseStack, ItemDisplayContext displayContext, int packedLight, int packedOverlay,
            int outlineColor, int[] tintLayers, List<BakedQuad> quads,
            ItemStackRenderState.FoilType foilType, CallbackInfo ci) {
        if (HandReplay.isReplaying()) {
            return;
        }
        ItemStack stack = CurrentItem.stack();
        if (stack.isEmpty() || quads.isEmpty()
                || !OutlineRenderer.shouldOutline(stack, CurrentItem.context())) {
            return;
        }
        if (OutlineRenderer.NATIVE_OUTLINE) {
            return; // native glowing-outline handles it (see ItemStackRenderStateMixin)
        }
        // A 3D resource pack replaces the flat paper doll with real geometry, so tracing its
        // texture would plaster a flat silhouette across a volume: ModelOutline traces the quads
        // themselves, which this hook already receives.
        float thickness = OutlineRenderer.thicknessPixels(stack)
                * com.mouba.custom_glow_enchantment_outline.client.DisplayScale.factor(CurrentItem.context());
        List<Hull> outlineQuads;
        if (ModelOutline.isFlat(quads)) {
            TextureAtlasSprite sprite = quads.get(0).materialInfo().sprite();
            outlineQuads = OutlineSilhouette.toHulls(OutlineSilhouette.build(sprite.contents(), thickness));
        } else {
            outlineQuads = ModelOutline.build(quads, thickness);
        }
        if (outlineQuads.isEmpty()) {
            return;
        }
        if (CurrentItem.handPhase()) {
            // First person (shader AND vanilla): capture here, replayed IMMEDIATELY at the
            // feature-dispatcher RETURN (finishHandAfterItem -> drawList) -- the exact faithful port of
            // the proven 26.1.2 recipe: hull color -> REDRAW the item over it -> depth stamp. The item
            // redraw is what keeps the item in front, identical to every other working version.
            com.mouba.custom_glow_enchantment_outline.client.OutlineDeferred.captureHand(
                    poseStack, stack, outlineQuads, quads, tintLayers, packedLight, packedOverlay,
                    foilType);
            if (com.mouba.custom_glow_enchantment_outline.client.IrisCompat.isShaderPackInUse()) {
                // SHADER: CANCEL the native (Punchy) item submit and let ONLY our redraw draw it. The
                // BASIC_COLOR outline hull is a thin border, so under Punchy the native ANIMATED item
                // still shows behind it while our static redraw paints on top -> a double image on 3D
                // animated items (trident, totem). Suppressing the native leaves a single copy (ours).
                // Our redraw keeps the captured swing/position pose + glint; only Punchy's per-bone
                // physics jiggle is dropped on the outlined item.
                ci.cancel();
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
