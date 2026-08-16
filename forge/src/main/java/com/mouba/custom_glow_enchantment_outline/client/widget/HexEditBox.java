package com.mouba.custom_glow_enchantment_outline.client.widget;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import javax.annotation.Nullable;
import java.util.Locale;

/**
 * A borderless, single-line {@link EditBox} sized to exactly the font's line height (8px), used
 * for the outline color hex field on {@code OutlineConfigScreen}. Vanilla's
 * {@code EditBox#renderWidget} bakes in cursor offsets (bar span k-1..k+10, i.e. 11px tall) tuned
 * for its normal bordered/padded boxes; on an 8px-tall borderless field those offsets read as
 * visibly off-center against the text. This class is a from-scratch, reflection-free rewrite of
 * {@code renderWidget} for exactly this widget's usage: borderless, single-line, no hint, no
 * formatter, no suggestion.
 * <p>
 * The key simplification vs. vanilla: this field's content can never exceed {@code maxLength 7}
 * (a leading '#' plus 6 hex digits) and 7 monospace hex characters never exceed the field's width,
 * so the text can never horizontally scroll -- vanilla's {@code displayPos} is always 0. That
 * means the whole text can just be drawn in one shot at {@code (getX(), getY())} with no
 * substring splitting, and the cursor/selection pixel positions can be computed directly from
 * {@code font.width(...)} instead of replaying vanilla's scroll math.
 * <p>
 * NOTE (1.19.2 port): the custom borderless {@code renderWidget} rewrite present in the 1.20.1+
 * version is dropped here -- 1.19.2's GUI rendering API (PoseStack + GuiComponent, no GuiGraphics,
 * EditBox renders through {@code renderButton}) differs enough that reusing vanilla's own
 * {@code EditBox} rendering is simpler; the cursor centering on the 8px field is marginally off
 * but functional. The clipboard/keyPressed behavior below is unchanged.
 */
public class HexEditBox extends EditBox {

    private final Font font;

    public HexEditBox(Font font, int x, int y, int width, int height, Component message) {
        super(font, x, y, width, height, message);
        this.font = font;
    }

    /**
     * Clipboard support tailored to a hex-color field. Vanilla's Ctrl+V inserts the raw clipboard
     * at the cursor and validates the RESULT against the filter -- pasting "#99CA01" into a field
     * already holding "#FFFFFF" produces a 14-char invalid value, so the paste is silently
     * rejected unless the user select-alls first. Instead: intercept paste, parse the clipboard
     * leniently ("#RRGGBB", "RRGGBB", "0xRRGGBB", or 3-digit shorthand "#ABC" -> "#AABBCC"), and
     * replace the WHOLE value on success. An unparseable clipboard is ignored, keeping the current
     * value. Bonus: Ctrl+C with no selection copies the whole value (vanilla only copies the
     * selection).
     */
    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (this.canConsumeInput() && Screen.isPaste(keyCode)) {
            String parsed = parseClipboardHex(Minecraft.getInstance().keyboardHandler.getClipboard());
            if (parsed != null) {
                this.setValue(parsed); // fires the filter + responder (live apply), like typing
            }
            return true; // swallow either way -- never let vanilla insert the raw clipboard
        }
        if (this.canConsumeInput() && Screen.isCopy(keyCode) && this.getHighlighted().isEmpty()) {
            Minecraft.getInstance().keyboardHandler.setClipboard(this.getValue());
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    /** Lenient clipboard parse: returns a normalized "#RRGGBB" (uppercase) or null if the
     *  clipboard doesn't contain a recognizable hex color. */
    @Nullable
    private static String parseClipboardHex(@Nullable String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim();
        if (s.startsWith("#")) {
            s = s.substring(1);
        } else if (s.regionMatches(true, 0, "0x", 0, 2)) {
            s = s.substring(2);
        }
        if (s.matches("[0-9a-fA-F]{6}")) {
            return "#" + s.toUpperCase(Locale.ROOT);
        }
        if (s.matches("[0-9a-fA-F]{3}")) {
            StringBuilder expanded = new StringBuilder("#");
            for (char c : s.toCharArray()) {
                expanded.append(c).append(c);
            }
            return expanded.toString().toUpperCase(Locale.ROOT);
        }
        return null;
    }
}
