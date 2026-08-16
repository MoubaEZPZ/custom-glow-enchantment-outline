package com.mouba.custom_glow_enchantment_outline.mixin;

import com.mouba.custom_glow_enchantment_outline.client.OutlineDeferred;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fabric replacement for NeoForge's AfterWeather stage. The frame graph has completed while
 * the world model-view matrix is still active, so the deferred vanilla outline can safely draw
 * over water, clouds, weather and other late world content. Shader mode uses the dedicated
 * translucent-terrain and hand hooks instead. */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {

    private static final String FRAME_GRAPH_EXECUTE =
            "Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder;execute("
                    + "Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;"
                    + "Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder$Inspector;)V";

    @Inject(
            method = "renderLevel",
            at = @At(value = "INVOKE", target = FRAME_GRAPH_EXECUTE, shift = At.Shift.AFTER)
    )
    private void custom_glow_enchantment_outline$replayAfterWorld(CallbackInfo ci) {
        OutlineDeferred.onAfterWeather();
    }
}
