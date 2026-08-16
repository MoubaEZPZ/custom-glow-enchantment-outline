package com.mouba.custom_glow_enchantment_outline.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mouba.custom_glow_enchantment_outline.client.CurrentItem;
import com.mouba.custom_glow_enchantment_outline.client.HandReplay;
import com.mouba.custom_glow_enchantment_outline.client.OutlineDeferred;
import com.mouba.custom_glow_enchantment_outline.client.OutlineRenderer;
import net.minecraft.client.model.object.projectile.TridentModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.special.TridentSpecialRenderer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.util.LightCoordsUtil;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The trident has no baked quads, so the paper-doll item replay in {@link OutlineDeferred} can't
 * keep it in front of the deferred outline. Here we capture the trident's model + pose at submit
 * HEAD so the deferred pass can redraw it over the outline -- into {@code SPECIAL_PENDING} for
 * third person ({@link OutlineDeferred#drawPending}) or {@code HAND_SPECIAL_PENDING} for first
 * person ({@link OutlineDeferred#finishHandAfterItem}), both replayed with the exact same
 * draw-order logic.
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
            return LightCoordsUtil.FULL_BRIGHT;
        }
        return packedLight;
    }

    @Inject(method = "submit", at = @At("HEAD"), cancellable = true)
    private void custom_glow_enchantment_outline$captureItem(
            PoseStack poseStack, SubmitNodeCollector collector,
            int packedLight, int packedOverlay, boolean flag, int outlineColor, CallbackInfo ci) {
        if (OutlineRenderer.NATIVE_OUTLINE) {
            return; // native glowing-outline; no deferred model replay needed
        }
        if (HandReplay.isReplaying()) {
            return;
        }
        ItemStack stack = CurrentItem.stack();
        if (!OutlineRenderer.shouldOutline(stack, CurrentItem.context())) {
            return;
        }
        TridentModel m = this.model;
        RenderType renderType = m.renderType(TridentModel.TEXTURE);
        OutlineDeferred.SpecialItemRenderer renderer = (ps, buffer) -> {
            m.root().render(ps, buffer, LightCoordsUtil.FULL_BRIGHT, packedOverlay, -1);
        };
        if (CurrentItem.handPhase()) {
            OutlineDeferred.captureHandSpecialItem(poseStack, renderType, renderer);
            if (com.mouba.custom_glow_enchantment_outline.client.IrisCompat.isShaderPackInUse()) {
                // SHADER: cancel Punchy's native trident so only our redraw shows (no double image).
                ci.cancel();
            }
        } else {
            OutlineDeferred.captureSpecialItem(poseStack, renderType, renderer);
        }
    }
}
