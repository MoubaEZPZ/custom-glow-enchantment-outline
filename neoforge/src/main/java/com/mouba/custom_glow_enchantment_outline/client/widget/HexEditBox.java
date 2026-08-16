package com.mouba.custom_glow_enchantment_outline.client.widget;

import net.minecraft.util.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import javax.annotation.Nullable;
import java.util.Locale;
import java.util.function.Predicate;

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
 * All state this needs (selection anchor, focus-blink timer, text color) is captured through
 * overrides of {@code EditBox}'s own public setters -- no reflection into private fields.
 */
public class HexEditBox extends EditBox {

    // Same literal value as EditBox's private CURSOR_INSERT_COLOR constant.
    private static final int CURSOR_COLOR = -3092272;
    // Straight-down (0, +1) black @ 40% alpha -- replaces vanilla's diagonal built-in shadow.
    private static final int SHADOW_COLOR = 0x66000000;

    private final Font font;
    private int textColor = DEFAULT_TEXT_COLOR;
    private int maxLength = 32;
    private int highlightPos = 0;
    private long focusedAtMillis = Util.getMillis();
    private Predicate<String> filter = value -> true;

    public HexEditBox(Font font, int x, int y, int width, int height, Component message) {
        super(font, x, y, width, height, message);
        this.font = font;
    }

    /** MC 26.x vanilla REMOVED EditBox#setFilter, so calling the inherited method blows up at runtime
     *  with NoSuchMethodError the moment the config screen is opened (reported in game on NeoForge
     *  26.2.0.59). Keep the same behaviour locally instead of relying on the superclass. */
    public void setFilter(Predicate<String> filter) {
        this.filter = filter;
    }

    @Override
    public void setValue(String value) {
        if (this.filter == null || this.filter.test(value)) {
            super.setValue(value);
        }
    }

    @Override
    public void insertText(String input) {
        if (this.filter == null || this.filter.test(input)) {
            super.insertText(input);
        }
    }

    @Override
    public void setTextColor(int color) {
        super.setTextColor(color);
        this.textColor = color;
    }

    @Override
    public void setMaxLength(int length) {
        super.setMaxLength(length);
        this.maxLength = length;
    }

    @Override
    public void setHighlightPos(int position) {
        super.setHighlightPos(position);
        this.highlightPos = Mth.clamp(position, 0, getValue().length());
    }

    @Override
    public void setFocused(boolean focused) {
        super.setFocused(focused);
        if (focused) {
            this.focusedAtMillis = Util.getMillis();
        }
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
    public boolean keyPressed(KeyEvent event) {
        if (this.canConsumeInput() && event.isPaste()) {
            String parsed = parseClipboardHex(Minecraft.getInstance().keyboardHandler.getClipboard());
            if (parsed != null) {
                this.setValue(parsed); // fires the filter + responder (live apply), like typing
            }
            return true; // swallow either way -- never let vanilla insert the raw clipboard
        }
        if (this.canConsumeInput() && event.isCopy() && this.getHighlighted().isEmpty()) {
            Minecraft.getInstance().keyboardHandler.setClipboard(this.getValue());
            return true;
        }
        return super.keyPressed(event);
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

    @Override
    public void extractWidgetRenderState(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTick) {
        if (!this.isVisible()) {
            return;
        }
        // Vanilla's bordered-sprite branch is dropped entirely: this widget is always
        // constructed with setBordered(false) (see OutlineConfigScreen).

        String value = this.getValue();
        int cursorPos = this.getCursorPosition();

        // Unbordered: text sits at the widget's own (x, y) directly, no +4 inset / no
        // (height-8)/2 vertical centering (vanilla only applies those when bordered). No scroll,
        // so the entire value is drawn in one shot rather than split around the cursor.
        int textX = this.getX();
        int textY = this.getY();

        if (!value.isEmpty()) {
            drawShadowed(guiGraphics, value, textX, textY, this.textColor);
        }

        int cursorX = textX + this.font.width(value.substring(0, cursorPos));

        // hasRoom == true means either the cursor isn't at the true end of the text, or there's no
        // room left to type more (maxLength reached) -- vanilla's own condition for drawing the
        // bar cursor instead of the trailing underscore.
        boolean hasRoom = cursorPos < value.length() || value.length() >= this.maxLength;
        boolean cursorBlinkOn = this.isFocused()
                && (Util.getMillis() - this.focusedAtMillis) / 300L % 2L == 0L;

        if (cursorBlinkOn) {
            if (hasRoom) {
                // Mid-text bar cursor, vertically centered on the 8px text. Vanilla spans
                // textY-1..textY+10 (11px: 1px above the text, 3px below) -- asymmetric on our
                // 8px-tall field. We span textY-1..textY+9 (10px: 1px above, 1px below) instead.
                guiGraphics.fill(cursorX, textY - 1, cursorX + 1, textY + 9, CURSOR_COLOR);
            } else {
                // End-of-text underscore, at the text's own baseline (textY) and the
                // next-character x (cursorX).
                drawShadowed(guiGraphics, "_", cursorX, textY, this.textColor);
            }
        }

        // Selection highlight: same textY-1..textY+10 span vanilla used for the bar cursor.
        int anchorPos = Mth.clamp(this.highlightPos, 0, value.length());
        if (anchorPos != cursorPos) {
            int anchorX = textX + this.font.width(value.substring(0, anchorPos));
            renderHighlightBox(guiGraphics, cursorX, textY - 1, anchorX - 1, textY + 1 + 9);
        }
    }

    /**
     * Draws {@code text} twice: a straight-down, 40%-alpha black shadow pass at {@code (x, y+1)},
     * then the real {@code color} at {@code (x, y)} -- both with the built-in diagonal shadow
     * disabled (the trailing {@code false} argument).
     */
    private void drawShadowed(GuiGraphicsExtractor guiGraphics, String text, int x, int y, int color) {
        guiGraphics.text(this.font, text, x, y + 1, SHADOW_COLOR, false);
        guiGraphics.text(this.font, text, x, y, color, false);
    }

    /** Inlined copy of {@code EditBox#renderHighlight} (private in vanilla, so unreachable from here). */
    private void renderHighlightBox(GuiGraphicsExtractor guiGraphics, int minX, int minY, int maxX, int maxY) {
        if (minX < maxX) {
            int i = minX;
            minX = maxX;
            maxX = i;
        }
        if (minY < maxY) {
            int j = minY;
            minY = maxY;
            maxY = j;
        }
        if (maxX > this.getX() + this.width) {
            maxX = this.getX() + this.width;
        }
        if (minX > this.getX() + this.width) {
            minX = this.getX() + this.width;
        }
        guiGraphics.fill(RenderPipelines.GUI_TEXT_HIGHLIGHT, minX, minY, maxX, maxY, -16776961);
    }
}
