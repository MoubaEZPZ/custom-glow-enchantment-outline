package com.mouba.custom_glow_enchantment_outline.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mouba.custom_glow_enchantment_outline.client.CurrentItem;
import com.mouba.custom_glow_enchantment_outline.client.OutlineRenderer;
import com.mouba.custom_glow_enchantment_outline.client.Hull;
import com.mouba.custom_glow_enchantment_outline.client.OutlineSilhouette;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * Trident and shield don't come through {@code submitItem} (they have no baked quads); they render
 * through the {@code specialRenderer} branch of {@code LayerRenderState.submit}. This hook fires
 * right after that special submit, at which point the pose has {@code transform.apply} applied
 * (item model space); the special model ({@code TridentModel}/{@code ShieldModel}) applies its own
 * {@code scale(1,-1,-1)} + /16 internally, so the mod replicates the flip here and lets
 * {@link OutlineRenderer#submitOutline} add the /16. The hardcoded grid geometry is fetched through
 * {@link OutlineRenderer#specialOutlineQuads} (NOT by referencing TridentOutline/ShieldOutline
 * directly -- that threw NoClassDefFoundError from this inner-class mixin context).
 */
@Mixin(ItemStackRenderState.LayerRenderState.class)
public abstract class LayerRenderStateMixin {

    private static final String SPECIAL_SUBMIT =
            "Lnet/minecraft/client/renderer/special/SpecialModelRenderer;submit("
                    + "Ljava/lang/Object;Lnet/minecraft/world/item/ItemDisplayContext;"
                    + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;"
                    + "IIZI)V";

    @Inject(method = "submit",
            at = @At(value = "INVOKE", target = SPECIAL_SUBMIT, shift = At.Shift.AFTER))
    private void custom_glow_enchantment_outline$specialOutline(
            PoseStack poseStack, SubmitNodeCollector nodeCollector, int packedLight, int packedOverlay,
            int outlineColor, CallbackInfo ci) {
        ItemStack stack = CurrentItem.stack();
        if (!OutlineRenderer.shouldOutline(stack, CurrentItem.context())) {
            return;
        }
        if (OutlineRenderer.NATIVE_OUTLINE) {
            return; // native glowing-outline handles trident/shield too
        }
        List<Hull> quads = OutlineRenderer.specialOutlineQuads(stack);
        if (quads.isEmpty()) {
            return;
        }
        poseStack.pushPose();
        // The special models flip Y/Z; replicate it. submitOutline/capture add the /16.
        poseStack.scale(1.0F, -1.0F, -1.0F);
        if (CurrentItem.handPhase()) {
            // Specials keep the ORIGINAL split: inline under vanilla, captured only under a shader.
            // Deferring the special outline like normal items forced the model to be redrawn over it,
            // and that redraw duplicated the native model+glint (trident flicker, shield glint erased).
            // Inline here, the native trident/shield model simply draws over the outline by itself.
            if (com.mouba.custom_glow_enchantment_outline.client.IrisCompat.isShaderPackInUse()) {
                com.mouba.custom_glow_enchantment_outline.client.OutlineDeferred.captureHandOutlineOnly(poseStack, stack, quads);
            } else {
                OutlineRenderer.submitOutline(nodeCollector.order(-1), poseStack, stack, quads);
            }
        } else {
            com.mouba.custom_glow_enchantment_outline.client.OutlineDeferred.captureOutlineOnly(poseStack, stack, quads);
        }
        poseStack.popPose();
    }
}
