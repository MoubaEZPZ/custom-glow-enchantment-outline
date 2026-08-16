package com.mouba.custom_glow_enchantment_outline.mixin;

import com.mouba.custom_glow_enchantment_outline.client.OutlineLatePass;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fires the outline's late replay pass (entity-coverage color fix + item repaint + depth stamp,
 * see {@code OutlineLatePass}) in the ONLY safe window of the frame: after the held
 * item has completely finished painting, before water renders. Verified against the decompiled
 * 1.21.1 {@code renderLevel}: the held-item sheet ({@code Sheets.translucentCullBlockSheet})
 * and all glint buffers flush right before the translucent section layer, and no NeoForge stage
 * event exists in between -- hence a direct injection at the translucent
 * {@code renderSectionLayer} calls. Ordinals over all 7 {@code renderSectionLayer} call sites:
 * 0..2 = solid/cutoutMipped/cutout, 3..4 = fabulous-branch translucent/tripwire, 5..6 =
 * normal-branch translucent/tripwire. Exactly one of ordinal 3 or 5 executes per frame
 * (fabulous vs normal); on the fabulous branch the stamp lands in the main target while water
 * renders into its own transparency target, so the fix is simply inert there, as accepted.
 */
// Priority 2000: Iris injects at the same translucent call sites to render the SOLID HAND
// (HandRenderer.renderSolid via iris$beginTranslucents); applying after it guarantees our
// callback runs once the hand geometry has actually been drawn and flushed, so the hand
// depth stamp lands after the item painted.
@Mixin(value = LevelRenderer.class, priority = 2000)
public abstract class LevelRendererMixin {

    private static final String RENDER_SECTION_LAYER =
            "Lnet/minecraft/client/renderer/LevelRenderer;renderSectionLayer("
                    + "Lnet/minecraft/client/renderer/RenderType;DDD"
                    + "Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;)V";

    /** Fabric replacement for NeoForge's AFTER_SKY frame-reset event. */
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void custom_glow_enchantment_outline$beginFrame(CallbackInfo ci) {
        OutlineLatePass.beginFrame();
    }

    @Inject(
            method = "renderLevel",
            at = {
                    @At(value = "INVOKE", target = RENDER_SECTION_LAYER, ordinal = 3),
                    @At(value = "INVOKE", target = RENDER_SECTION_LAYER, ordinal = 5)
            }
    )
    private void custom_glow_enchantment_outline$stampDepthBeforeWater(CallbackInfo ci) {
        OutlineLatePass.drawPending();
    }
}
