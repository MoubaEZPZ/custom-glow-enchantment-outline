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

/**
 * Replays third-person outlines inside Iris' translucent-terrain phase, before water. Wrapping the
 * LevelRenderer call is reliable with Sodium 0.9: Sodium cancels the body of renderGroup, so a
 * normal injection in that method can be skipped depending on callback ordering.
 */
@Mixin(value = LevelRenderer.class, priority = 500)
public abstract class LevelRendererMixin {

    @WrapOperation(
            method = {"lambda$addMainPass$0", "lambda$addMainPass$1"},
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
