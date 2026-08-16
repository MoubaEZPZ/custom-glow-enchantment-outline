package com.mouba.custom_glow_enchantment_outline.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mouba.custom_glow_enchantment_outline.client.CurrentItem;
import com.mouba.custom_glow_enchantment_outline.client.OutlineDeferred;
import com.mouba.custom_glow_enchantment_outline.client.OutlineRenderer;
import net.minecraft.client.model.object.projectile.TridentModel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.special.TridentSpecialRenderer;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * THIRD-PERSON only: the trident has no baked quads, so the paper-doll item replay in
 * {@link OutlineDeferred} can't keep it in front of the deferred outline. Here we capture the
 * trident's model + pose at submit HEAD so the deferred pass can redraw it over the outline (same
 * "draw the item last" principle as first person). First person still submits immediately via
 * {@code LayerRenderStateMixin}, so we skip when {@code handPhase()} is true.
 */
@Mixin(TridentSpecialRenderer.class)
public abstract class TridentSpecialRendererMixin {

    @Shadow
    @Final
    private TridentModel model;

    /** Fullbright the trident when it has an outline (first person + third-person mid-world).
     *  packedLight is the first int arg of submit. */
    @ModifyVariable(method = "submit", at = @At("HEAD"), ordinal = 0, argsOnly = true)
    private int custom_glow_enchantment_outline$fullbright(int packedLight) {
        if (OutlineRenderer.shouldOutline(CurrentItem.stack(), CurrentItem.context())) {
            return LightTexture.FULL_BRIGHT;
        }
        return packedLight;
    }

    @Inject(method = "submit", at = @At("HEAD"))
    private void custom_glow_enchantment_outline$captureItem(
            ItemDisplayContext displayContext, PoseStack poseStack, SubmitNodeCollector collector,
            int packedLight, int packedOverlay, boolean flag, int outlineColor, CallbackInfo ci) {
        if (OutlineRenderer.NATIVE_OUTLINE) {
            return; // native glowing-outline; no deferred model replay needed
        }
        // Vanilla first person submits the special outline INLINE (see LayerRenderStateMixin) and the
        // native model renders over it by itself -> no replay capture here. Capturing + redrawing the
        // model there instead duplicated the native draw: the redraw z-fought the native model (trident
        // glint flickering) and, without a matching glint pass, painted OVER the native glint (shield
        // lost its glint). Shader first person captures to the HAND list (replayed at the hand RETURN);
        // third person (any) captures to the WORLD list.
        boolean shader = com.mouba.custom_glow_enchantment_outline.client.IrisCompat.isShaderPackInUse();
        if (CurrentItem.handPhase() && !shader) {
            return;
        }
        ItemStack stack = CurrentItem.stack();
        if (!OutlineRenderer.shouldOutline(stack, CurrentItem.context())) {
            return;
        }
        TridentModel m = this.model;
        RenderType renderType = m.renderType(TridentModel.TEXTURE);
        OutlineDeferred.SpecialItemRenderer renderer = (ps, buffer) -> {
            ps.scale(1.0f, -1.0f, -1.0f);
            m.root().render(ps, buffer, LightTexture.FULL_BRIGHT, packedOverlay, -1);
        };
        if (CurrentItem.handPhase()) {
            OutlineDeferred.captureHandSpecialItem(poseStack, renderType, renderer);
        } else {
            OutlineDeferred.captureSpecialItem(poseStack, renderType, renderer);
        }
    }
}
