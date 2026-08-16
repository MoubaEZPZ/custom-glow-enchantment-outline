package com.mouba.custom_glow_enchantment_outline.util;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.mouba.custom_glow_enchantment_outline.CustomGlowEnchantmentOutline;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Plain Gson-persisted settings, edited live through {@code OutlineConfigScreen} -- deliberately
 * not a NeoForge {@code ModConfigSpec}, since the mod ships its own custom config screen rather
 * than relying on NeoForge's auto-generated config-screen factory.
 */
public final class OutlineConfig {

    private static final Logger LOGGER = LoggerFactory.getLogger("CustomGlowEnchantmentOutline/Config");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = Minecraft.getInstance().gameDirectory.toPath()
            .resolve("config").resolve(CustomGlowEnchantmentOutline.MODID + ".json");

    /** The three outline styles (deliberately NOT a free slider: fixed fractions of a texture
     *  pixel keep the outline exactly on the texel grid, so it always hugs the silhouette
     *  cleanly). */
    public static final String STYLE_THIN = "thin";
    public static final String STYLE_THICK = "thick";
    public static final String STYLE_LARGE = "large";
    public static final float THIN_THICKNESS_PIXELS = 0.25f;
    public static final float THICK_THICKNESS_PIXELS = 0.5f;
    public static final float LARGE_THICKNESS_PIXELS = 1.0f;

    /** RGB (rainbow) modes: off, or whole-outline hue cycling. (A "vertical" travelling-gradient
     *  mode existed briefly and was removed at the user's request.) */
    public static final String RAINBOW_OFF = "off";
    public static final String RAINBOW_GLOBAL = "global";

    public static final String DEFAULT_COLOR_HEX = "#D088FC";
    public static final String DEFAULT_TOTEM_COLOR_HEX = "#FFF3A5";

    public static final OutlineConfig INSTANCE = load();

    /** RGB animation speed, 0.01..1.0 -- 0.5 is the speed the effect always ran at before this
     *  setting existed, so it's the neutral default. */
    public static final float DEFAULT_RAINBOW_SPEED = 0.5f;

    // Weapons/Tools settings (any enchanted held item).
    public boolean outlineEnabled = true;
    public String outlineStyle = STYLE_THICK;
    public String colorHex = DEFAULT_COLOR_HEX;
    public String rainbowMode = RAINBOW_OFF;
    public float rainbowSpeed = DEFAULT_RAINBOW_SPEED;
    public boolean durabilityAlertEnabled = true;
    /** Separate kill-switch for the shield's outline (it follows the weapons group otherwise). */
    public boolean shieldEnabled = true;

    // Totem of Undying settings (own group: the totem is outlined while held regardless of
    // enchantments, with its own style/color/RGB -- no durability alert, it isn't damageable).
    public boolean totemEnabled = true;
    public String totemOutlineStyle = STYLE_THICK;
    public String totemColorHex = DEFAULT_TOTEM_COLOR_HEX;
    public String totemRainbowMode = RAINBOW_OFF;
    public float totemRainbowSpeed = DEFAULT_RAINBOW_SPEED;

    private static OutlineConfig load() {
        if (Files.isRegularFile(FILE)) {
            try (Reader reader = Files.newBufferedReader(FILE, StandardCharsets.UTF_8)) {
                OutlineConfig loaded = GSON.fromJson(reader, OutlineConfig.class);
                if (loaded != null) {
                    loaded.sanitize();
                    return loaded;
                }
            } catch (IOException | JsonParseException e) {
                LOGGER.warn("Failed to read {}, falling back to defaults", FILE, e);
            }
        }
        return new OutlineConfig();
    }

    public void save() {
        sanitize();
        try {
            Files.createDirectories(FILE.getParent());
            try (Writer writer = Files.newBufferedWriter(FILE, StandardCharsets.UTF_8)) {
                GSON.toJson(this, writer);
            }
        } catch (IOException e) {
            LOGGER.warn("Failed to write {}", FILE, e);
        }
    }

    private void sanitize() {
        outlineStyle = sanitizeStyle(outlineStyle);
        totemOutlineStyle = sanitizeStyle(totemOutlineStyle);
        rainbowMode = sanitizeRainbowMode(rainbowMode);
        totemRainbowMode = sanitizeRainbowMode(totemRainbowMode);
        if (!(rainbowSpeed >= 0.01f && rainbowSpeed <= 1.0f)) { // also catches NaN
            rainbowSpeed = DEFAULT_RAINBOW_SPEED;
        }
        if (!(totemRainbowSpeed >= 0.01f && totemRainbowSpeed <= 1.0f)) {
            totemRainbowSpeed = DEFAULT_RAINBOW_SPEED;
        }
        if (colorHex == null || !colorHex.matches("#[0-9a-fA-F]{6}")) {
            colorHex = DEFAULT_COLOR_HEX;
        }
        if (totemColorHex == null || !totemColorHex.matches("#[0-9a-fA-F]{6}")) {
            totemColorHex = DEFAULT_TOTEM_COLOR_HEX;
        }
    }

    private static String sanitizeStyle(String style) {
        if (STYLE_THIN.equals(style) || STYLE_THICK.equals(style) || STYLE_LARGE.equals(style)) {
            return style;
        }
        // "fine" was the old name of the 0.5px tier, renamed "thick" when the 0.25px tier
        // was added below it -- migrate rather than reset.
        return "fine".equals(style) ? STYLE_THICK : STYLE_LARGE;
    }

    private static String sanitizeRainbowMode(String mode) {
        if (RAINBOW_OFF.equals(mode) || RAINBOW_GLOBAL.equals(mode)) {
            return mode;
        }
        return "vertical".equals(mode) ? RAINBOW_GLOBAL : RAINBOW_OFF;
    }

    public static float styleThicknessPixels(String style) {
        return switch (style) {
            case STYLE_THIN -> THIN_THICKNESS_PIXELS;
            case STYLE_THICK -> THICK_THICKNESS_PIXELS;
            default -> LARGE_THICKNESS_PIXELS;
        };
    }

    public float thicknessPixels() {
        return styleThicknessPixels(outlineStyle);
    }

    public float totemThicknessPixels() {
        return styleThicknessPixels(totemOutlineStyle);
    }

    public int colorRgb() {
        return Integer.parseInt(colorHex.substring(1), 16);
    }

    public int totemColorRgb() {
        return Integer.parseInt(totemColorHex.substring(1), 16);
    }
}
