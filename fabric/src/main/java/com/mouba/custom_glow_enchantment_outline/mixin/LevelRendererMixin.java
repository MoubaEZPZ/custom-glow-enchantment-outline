package com.mouba.custom_glow_enchantment_outline.mixin;

import com.mouba.custom_glow_enchantment_outline.client.OutlineLatePass;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fires the outline's late replay pass after the held item finished painting, before the
 * translucent chunk layer (water) renders. In 1.20.1 the chunk-layer method is
 * {@code renderChunkLayer(RenderType, PoseStack, double, double, double, Matrix4f)}; the held-item
 * sheet ({@code Sheets.translucentCullBlockSheet}) and glints flush right before it, with no
 * Forge stage event in between. Ordinals over the 7 {@code renderChunkLayer} call sites:
 * 0..2 = solid/cutoutMipped/cutout, 3..4 = fabulous-branch translucent/tripwire, 5..6 =
 * normal-branch translucent/tripwire. Exactly one of ordinal 3 or 5 executes per frame.
 * <p>
 * Priority 2000: under Iris the solid hand renders at the same translucent injection point;
 * applying after it guarantees our callback runs once the hand geometry has been drawn.
 */
@Mixin(value = LevelRenderer.class, priority = 2000)
public abstract class LevelRendererMixin {

    private static final String RENDER_CHUNK_LAYER =
            "Lnet/minecraft/client/renderer/LevelRenderer;renderChunkLayer("
                    + "Lnet/minecraft/client/renderer/RenderType;Lcom/mojang/blaze3d/vertex/PoseStack;"
                    + "DDDLorg/joml/Matrix4f;)V";

    /** Fabric replacement for Forge's AFTER_SKY frame-reset event. At renderLevel HEAD no held
     * item for the new frame has been captured yet, so stale entries can be discarded safely. */
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void custom_glow_enchantment_outline$beginFrame(CallbackInfo ci) {
        OutlineLatePass.beginFrame();
    }

    @Inject(
            method = "renderLevel",
            at = {
                    @At(value = "INVOKE", target = RENDER_CHUNK_LAYER, ordinal = 3),
                    @At(value = "INVOKE", target = RENDER_CHUNK_LAYER, ordinal = 5)
            }
    )
    private void custom_glow_enchantment_outline$replayBeforeWater(CallbackInfo ci) {
        OutlineLatePass.drawPending();
    }
}
