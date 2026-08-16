package com.mouba.custom_glow_enchantment_outline.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mouba.custom_glow_enchantment_outline.client.IrisCompat;
import com.mouba.custom_glow_enchantment_outline.client.OutlineDeferred;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Two third-person replay hooks on {@code LevelRenderer} (Fabric has no NeoForge render-stage
 * events, so both live here):
 * <ul>
 *   <li><b>Vanilla</b>: after {@code FrameGraphBuilder.execute}, the frame graph has finished while
 *       the world model-view matrix is still active, so the deferred outline can draw over water,
 *       clouds and weather -- the Fabric stand-in for NeoForge's {@code AfterWeather} stage.
 *   <li><b>Shader</b>: a {@code WrapOperation} around {@code ChunkSectionsToRender.renderGroup}
 *       replays inside Iris' translucent-terrain phase, before water. Wrapping the LevelRenderer
 *       call is reliable with Sodium 0.9 (Sodium cancels the body of {@code renderGroup}, so a plain
 *       injection there can be skipped depending on callback ordering); priority 500 keeps this
 *       wrapper inside Iris' higher-priority terrain-phase wrapper.
 * </ul>
 */
@Mixin(value = LevelRenderer.class, priority = 500)
public abstract class LevelRendererMixin {

    private static final String FRAME_GRAPH_EXECUTE =
            "Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder;execute("
                    + "Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;"
                    + "Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder$Inspector;)V";

    @Inject(
            method = "render",
            at = @At(value = "INVOKE", target = FRAME_GRAPH_EXECUTE, shift = At.Shift.AFTER)
    )
    private void custom_glow_enchantment_outline$replayAfterWorld(CallbackInfo ci) {
        OutlineDeferred.onAfterWeather();
    }

    @WrapOperation(
            method = "lambda$addMainPass$0",
            at = @At(value = "INVOKE", target =
                    "Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;renderGroup("
                            + "Lnet/minecraft/client/renderer/chunk/ChunkSectionLayerGroup;"
                            + "Lcom/mojang/blaze3d/textures/GpuSampler;)V"),
            require = 1)
    private void custom_glow_enchantment_outline$replayBeforeTranslucent(
            ChunkSectionsToRender instance, ChunkSectionLayerGroup group, GpuSampler sampler,
            Operation<Void> original) {
        // Iris' higher-priority wrapper is outside this one: its terrain phase is already active
        // here. Replay before invoking Sodium's cancellable terrain draw so water remains behind.
        if (group == ChunkSectionLayerGroup.TRANSLUCENT && IrisCompat.isShaderPackInUse()) {
            OutlineDeferred.drawPending();
        }
        original.call(instance, group, sampler);
    }
}
