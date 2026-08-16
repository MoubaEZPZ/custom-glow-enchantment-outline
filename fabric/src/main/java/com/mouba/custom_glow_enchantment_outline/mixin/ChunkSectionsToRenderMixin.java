package com.mouba.custom_glow_enchantment_outline.mixin;

import com.mojang.blaze3d.textures.GpuSampler;
import com.mouba.custom_glow_enchantment_outline.client.IrisCompat;
import com.mouba.custom_glow_enchantment_outline.client.OutlineDeferred;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * SHADER-ONLY third-person replay trigger. Iris sets its {@code WorldRenderingPhase} ambiently and
 * ONLY during the wrapped terrain/cloud/weather draws (it resets to NONE between them), so any
 * NeoForge stage event -- including AfterWeather -- fires at phase NONE, where the mod's custom hull
 * render type gets no gbuffer program and is discarded. Iris wraps {@code renderGroup} with
 * {@code iris$beginTerrainLayer}, which sets the terrain phase for the duration of the call and
 * resets to NONE only AFTER it returns. At the HEAD of {@code renderGroup(TRANSLUCENT)} the phase
 * is already {@code TERRAIN_TRANSLUCENT} (so the custom hull renders), while water has not been
 * drawn yet. Replaying here matches the working 1.21.1 ordering: outline color, item repaint and
 * full-volume depth stamp all land before water and the later translucent composites.
 */
// Sodium injects a cancellable callback at the same HEAD and replaces renderGroup completely.
// Mixins with a lower priority are applied later, which places their HEAD callback before callbacks
// already injected there. Priority 500 therefore lets the replay run while Iris' terrain phase is
// active, immediately before Sodium cancels vanilla and draws its own translucent terrain.
@Mixin(value = ChunkSectionsToRender.class, priority = 500)
public abstract class ChunkSectionsToRenderMixin {

    @Inject(method = "renderGroup", at = @At("HEAD"))
    private void custom_glow_enchantment_outline$replayBeforeTranslucent(
            ChunkSectionLayerGroup group, GpuSampler sampler, CallbackInfo ci) {
        if (group == ChunkSectionLayerGroup.TRANSLUCENT && IrisCompat.isShaderPackInUse()) {
            OutlineDeferred.drawPending();
        }
    }
}
