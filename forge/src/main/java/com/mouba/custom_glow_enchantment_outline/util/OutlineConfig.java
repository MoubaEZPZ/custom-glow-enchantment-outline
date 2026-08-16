package com.mouba.custom_glow_enchantment_outline.util;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.mouba.custom_glow_enchantment_outline.CustomGlowEnchantmentOutline;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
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

    /** Thickness is a 5-level SLIDER (see {@link #weaponsLevelThicknessPixels}), deliberately not a free
     *  float: fixed fractions of a texture pixel keep the outline exactly on the texel grid, so it
     *  always hugs the silhouette cleanly. Levels 1/3/5 are the original thin/thick/large tiers;
     *  2/4 are the in-between stops the old 3-way cycle button couldn't reach. */
    private static final String STYLE_THIN = "thin";
    private static final String STYLE_THICK = "thick";
    private static final String STYLE_LARGE = "large";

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
    public int outlineThickness = 3;
    /** Old style-cycle field, kept ONLY so {@link #sanitize()} can migrate a pre-1.1.0 config's
     *  string style into {@link #outlineThickness} once; nulled out immediately after so Gson
     *  drops it from every save from then on (see {@link #sanitize()}). */
    public String outlineStyle;
    public String colorHex = DEFAULT_COLOR_HEX;
    public String rainbowMode = RAINBOW_OFF;
    public float rainbowSpeed = DEFAULT_RAINBOW_SPEED;
    public boolean durabilityAlertEnabled = true;
    /** Separate kill-switch for the shield's outline (it follows the weapons group otherwise). */
    public boolean shieldEnabled = true;

    // Totem of Undying settings (own group: the totem is outlined while held regardless of
    // enchantments, with its own thickness/color/RGB -- no durability alert, it isn't damageable).
    public boolean totemEnabled = true;
    public int totemThickness = 3;
    /** See {@link #outlineStyle}'s javadoc -- same one-time migration, totem side. */
    public String totemOutlineStyle;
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
        // v1.0.x -> v1.1.0 migration: Gson deserializes without running field initializers, so a
        // pre-1.1.0 JSON (which never had these ints) leaves them at Java's own default, 0 --
        // exactly the "unset" sentinel to key the migration off. A brand-new OutlineConfig() never
        // reaches sanitize() with 0 here (see load()), so this never misfires on a fresh config.
        if (outlineThickness == 0) {
            outlineThickness = thicknessFromOldStyle(outlineStyle);
        }
        if (totemThickness == 0) {
            totemThickness = thicknessFromOldStyle(totemOutlineStyle);
        }
        outlineThickness = Mth.clamp(outlineThickness, 1, 5);
        totemThickness = Mth.clamp(totemThickness, 1, 5);
        // Migration done -- null the old fields so Gson (which skips nulls by default) drops them
        // from every save from now on.
        outlineStyle = null;
        totemOutlineStyle = null;
        rainbowMode = sanitizeRainbowMode(rainbowMode);
        totemRainbowMode = sanitizeRainbowMode(totemRainbowMode);
        // RGB is a SINGLE shared setting now (one mode + one speed, above Done), so keep the totem
        // fields mirrored: an older config with diverging values would otherwise desync the two
        // outlines even though the screen only exposes one control.
        totemRainbowMode = rainbowMode;
        if (!(rainbowSpeed >= 0.01f && rainbowSpeed <= 1.0f)) { // also catches NaN
            rainbowSpeed = DEFAULT_RAINBOW_SPEED;
        }
        totemRainbowSpeed = rainbowSpeed;
        if (colorHex == null || !colorHex.matches("#[0-9a-fA-F]{6}")) {
            colorHex = DEFAULT_COLOR_HEX;
        }
        if (totemColorHex == null || !totemColorHex.matches("#[0-9a-fA-F]{6}")) {
            totemColorHex = DEFAULT_TOTEM_COLOR_HEX;
        }
    }

    /** thin -> 1, thick/"fine" (fine was thick's old pre-rename name) -> 3, large -> 5; anything
     *  else (null, or a corrupted value) falls back to 3, the tier the old string field itself
     *  defaulted to. */
    private static int thicknessFromOldStyle(String style) {
        if (STYLE_THIN.equals(style)) {
            return 1;
        }
        if (STYLE_THICK.equals(style) || "fine".equals(style)) {
            return 3;
        }
        if (STYLE_LARGE.equals(style)) {
            return 5;
        }
        return 3;
    }

    private static String sanitizeRainbowMode(String mode) {
        if (RAINBOW_OFF.equals(mode) || RAINBOW_GLOBAL.equals(mode)) {
            return mode;
        }
        return "vertical".equals(mode) ? RAINBOW_GLOBAL : RAINBOW_OFF;
    }

    /** The two groups share ONE geometric x-sqrt(2) sequence of texel thicknesses
     *  (...0.177, 0.25, 0.354, 0.5, 0.707, 1.0...): every slider notch is a perceptually equal step
     *  (the original thin/thick/large tiers 0.25/0.5/1.0 already double every two steps, so the
     *  geometric mean is the consistent in-between). The two groups just take a different 5-term
     *  WINDOW of it:
     *  <ul>
     *    <li>Totem  levels 1..5 -> 0.25, 0.354, 0.5, 0.707, 1.0</li>
     *    <li>Weapons/tools levels 1..5 -> 0.177, 0.25, 0.354, 0.5, 0.707 -- shifted one step FINER
     *        (dropped the 1.0 top tier, added a finer 0.177 bottom tier), at the user's request so
     *        held weapons/tools can wear a thinner rim than the totem.</li>
     *  </ul>
     *  Out-of-range input clamps to the nearest valid level instead of throwing. */
    private static final float[] TOTEM_TIERS   = {0.25F, 0.35355F, 0.5F, 0.70711F, 1.0F};
    private static final float[] WEAPONS_TIERS = {0.17678F, 0.25F, 0.35355F, 0.5F, 0.70711F};

    public static float weaponsLevelThicknessPixels(int level) {
        return WEAPONS_TIERS[Mth.clamp(level, 1, 5) - 1];
    }

    public static float totemLevelThicknessPixels(int level) {
        return TOTEM_TIERS[Mth.clamp(level, 1, 5) - 1];
    }

    public float thicknessPixels() {
        return weaponsLevelThicknessPixels(outlineThickness);
    }

    public float totemThicknessPixels() {
        return totemLevelThicknessPixels(totemThickness);
    }

    public int colorRgb() {
        return Integer.parseInt(colorHex.substring(1), 16);
    }

    public int totemColorRgb() {
        return Integer.parseInt(totemColorHex.substring(1), 16);
    }
}
