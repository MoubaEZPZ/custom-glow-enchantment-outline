package com.mouba.custom_glow_enchantment_outline.client;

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
