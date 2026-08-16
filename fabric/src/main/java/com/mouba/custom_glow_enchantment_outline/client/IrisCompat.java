package com.mouba.custom_glow_enchantment_outline.client;

import com.mojang.blaze3d.pipeline.RenderPipeline;

import java.lang.reflect.Method;

/**
 * Reflection-only bridge to the Iris API (no compile/runtime dependency). Iris's SHADOW pass
 * re-renders every entity -- including the local player and their held item -- from the sun's
 * point of view, with the shadow projection/modelview. Outlining those draws is useless (they
 * only exist to cast shadows) and actively harmful: their records would be replayed into the
 * main pass with sun-space matrices, painting displaced ghosts. Everything outline-related is
 * skipped while the shadow pass is rendering.
 */
public final class IrisCompat {

    private static final Object API;
    private static final Method IS_RENDERING_SHADOW_PASS;
    private static final Method IS_SHADER_PACK_IN_USE;

    /** Iris' first-person HandRenderer singleton + its pass-state probes, for the Punchy fix (see
     *  {@link #isHandTranslucentPass()}). */
    private static final Object HAND_RENDERER;
    private static final Method HAND_IS_ACTIVE;
    private static final Method HAND_IS_RENDERING_SOLID;

    static {
        Object api = null;
        Method shadow = null;
        Method inUse = null;
        try {
            Class<?> apiClass = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            api = apiClass.getMethod("getInstance").invoke(null);
            shadow = apiClass.getMethod("isRenderingShadowPass");
            inUse = apiClass.getMethod("isShaderPackInUse");
        } catch (Throwable absent) {
            // Iris not installed (or incompatible API) -- treated as "never in shadow pass",
            // "no shader pack".
        }
        API = api;
        IS_RENDERING_SHADOW_PASS = shadow;
        IS_SHADER_PACK_IN_USE = inUse;

        Object handRenderer = null;
        Method handIsActive = null;
        Method handIsRenderingSolid = null;
        try {
            Class<?> hr = Class.forName("net.irisshaders.iris.pathways.HandRenderer");
            handRenderer = hr.getField("INSTANCE").get(null);
            handIsActive = hr.getMethod("isActive");
            handIsRenderingSolid = hr.getMethod("isRenderingSolid");
        } catch (Throwable absent) {
            // Iris absent / internal renamed -- treated as "never the translucent hand pass".
        }
        HAND_RENDERER = handRenderer;
        HAND_IS_ACTIVE = handIsActive;
        HAND_IS_RENDERING_SOLID = handIsRenderingSolid;
    }

    private IrisCompat() {
    }

    public static boolean isShadowPass() {
        return invokeBool(IS_RENDERING_SHADOW_PASS);
    }

    /** True only when Iris is present AND an actual shader pack is active -- the only case that
     *  needs the first-person hand depth stamp (vanilla draws the hand after water/clouds with a
     *  cleared depth buffer, so nothing can bleed over it there). */
    public static boolean isShaderPackInUse() {
        return invokeBool(IS_SHADER_PACK_IN_USE);
    }

    /**
     * True while Iris is rendering the first-person hand in its TRANSLUCENT pass (active + not the
     * solid pass). Iris renders the hand in two passes (HAND_SOLID then HAND_TRANSLUCENT). Vanilla
     * only submits a solid held item into the solid pass, but Punchy re-renders the held item in
     * BOTH passes (its first-person model render runs at {@code submitHandsWithItems} HEAD, which
     * Iris' {@code skipTranslucentHands} does not cancel). So with Punchy our outline would replay in
     * the translucent pass too -- and there the BASIC_COLOR hull composites on top of the item (like
     * the block-selection box), which is exactly the "outline over item, only under shader" bug. We
     * therefore replay ONLY in the solid pass and skip this one.
     */
    public static boolean isHandTranslucentPass() {
        if (HAND_RENDERER == null || HAND_IS_ACTIVE == null || HAND_IS_RENDERING_SOLID == null) {
            return false;
        }
        try {
            return (Boolean) HAND_IS_ACTIVE.invoke(HAND_RENDERER)
                    && !((Boolean) HAND_IS_RENDERING_SOLID.invoke(HAND_RENDERER));
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Registers a custom RenderPipeline as one of Iris's known shader pipelines. Since 1.21.11,
     * Iris replaces programs by RenderPipeline identity; an unknown custom pipeline is discarded
     * while a shader pack is active. Iris exposes assignPipeline publicly, but this bridge stays
     * reflection-only so the mod still has no hard Iris dependency.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static boolean assignPipeline(RenderPipeline pipeline, String shaderKeyName) {
        try {
            Class<?> pipelines = Class.forName("net.irisshaders.iris.pipeline.IrisPipelines");
            Class<? extends Enum> shaderKey = (Class<? extends Enum>) Class.forName(
                    "net.irisshaders.iris.pipeline.programs.ShaderKey").asSubclass(Enum.class);
            Object key = Enum.valueOf(shaderKey, shaderKeyName);
            pipelines.getMethod("assignPipeline", RenderPipeline.class, shaderKey)
                    .invoke(null, pipeline, key);
            return true;
        } catch (Throwable absentOrIncompatible) {
            return false;
        }
    }

    private static boolean invokeBool(Method method) {
        if (API == null || method == null) {
            return false;
        }
        try {
            return (Boolean) method.invoke(API);
        } catch (Throwable t) {
            return false;
        }
    }
}
