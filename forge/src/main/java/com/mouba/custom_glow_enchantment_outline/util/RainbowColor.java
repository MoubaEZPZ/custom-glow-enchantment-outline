package com.mouba.custom_glow_enchantment_outline.util;

import net.minecraft.util.Mth;

/** Cycles a full rainbow hue at a fixed rate, keyed off a millisecond timestamp so every renderer
 *  reading the same clock stays in sync without needing shared mutable state. */
public final class RainbowColor {

    private RainbowColor() {}

    public static float[] rgb(long millis) {
        float hue = (float) ((millis / 8.0 % 360.0) / 360.0);
        int packed = Mth.hsvToRgb(hue, 1f, 1f);
        float r = ((packed >> 16) & 0xFF) / 255f;
        float g = ((packed >> 8) & 0xFF) / 255f;
        float b = (packed & 0xFF) / 255f;
        return new float[] { r, g, b };
    }
}
