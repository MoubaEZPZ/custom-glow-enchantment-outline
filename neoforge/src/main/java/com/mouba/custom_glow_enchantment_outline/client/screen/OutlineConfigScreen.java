package com.mouba.custom_glow_enchantment_outline.client.screen;

import com.mouba.custom_glow_enchantment_outline.client.widget.HexEditBox;
import com.mouba.custom_glow_enchantment_outline.client.widget.IconButton;
import com.mouba.custom_glow_enchantment_outline.util.OutlineConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

import java.util.Locale;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * F7 config menu, two columns of identical controls: LEFT = Totem of Undying, RIGHT =
 * Weapons/Tools (any enchanted held item). Each column: outline On/Off, thickness (5-level
 * slider), color (framed hex box + picker button + reset), RGB mode, RGB speed; the weapons
 * column additionally has the durability-alert toggle (the totem has no durability). A plain
 * vanilla-styled {@link Screen}, private constructor + static {@code open()} helper. Every
 * control writes straight into {@link OutlineConfig#INSTANCE} live (so changes preview
 * immediately in-world) and the whole config is persisted once on close.
 */
public class OutlineConfigScreen extends Screen {

    private static final Pattern HEX_TYPING_FILTER = Pattern.compile("^#[0-9a-fA-F]{0,6}$");
    private static final Pattern HEX_COMPLETE = Pattern.compile("#[0-9a-fA-F]{6}");
    private static final int HEX_COLOR_INCOMPLETE = 0xFFFF5555;
    private static final int HEX_COLOR_COMPLETE = 0xFFFFFFFF;

    private static final int ROW_PITCH = 24;
    /** section titles row + 7 control rows (weapons column is the tallest) + done row. */
    private static final int ROW_COUNT = 11;
    private static final int COL_W = 200;
    private static final int COL_GAP = 12;

    // Color row layout, relative to each column's left edge: label at 0 (drawn text), framed hex
    // box, square picker button, reset button -- the three fill the rest of the column width
    // (42 + 56 + 4 + 20 + 4 + 74 = 200 = COL_W).
    private static final int COLOR_FRAME_X = 42;
    private static final int COLOR_FRAME_W = 56;
    private static final int COLOR_FRAME_H = 20;
    private static final int COLOR_PICKER_X = 102;
    private static final int COLOR_PICKER_SIZE = 20;
    private static final int COLOR_RESET_X = 126;
    private static final int COLOR_RESET_W = 74;
    /** Row index (0-based, under the section-title row) of the color row in both columns. */
    private static final int COLOR_ROW = 2;

    private final OutlineConfig config = OutlineConfig.INSTANCE;

    private HexEditBox colorBox;
    private HexEditBox totemColorBox;

    private OutlineConfigScreen() {
        super(Component.translatable("screen.custom_glow_enchantment_outline.config.title"));
    }

    public static void open() {
        Minecraft.getInstance().setScreenAndShow(new OutlineConfigScreen());
    }

    private int top() {
        return height / 2 - (ROW_COUNT * ROW_PITCH) / 2;
    }

    private int leftColX() {
        return width / 2 - COL_W - COL_GAP / 2;
    }

    private int rightColX() {
        return width / 2 + COL_GAP / 2;
    }

    private int rowY(int row) {
        return top() + ROW_PITCH * (1 + row);
    }

    @Override
    protected void init() {
        // Columns swapped at the user's request: Totem on the LEFT, Weapons/Tools on the RIGHT.
        int totemX = leftColX();
        int weaponsX = rightColX();

        // ---- Weapons/Tools column (right) ----
        addRenderableWidget(onOffButton(weaponsX, rowY(0),
                () -> config.outlineEnabled, v -> config.outlineEnabled = v));
        addRenderableWidget(new ThicknessSlider(weaponsX, rowY(1), COL_W, 20,
                config.outlineThickness, v -> config.outlineThickness = v));
        colorBox = addColorRow(weaponsX, config.colorHex, OutlineConfig.DEFAULT_COLOR_HEX,
                v -> config.colorHex = v);
        addRenderableWidget(Button.builder(alertLabel(), b -> {
                    config.durabilityAlertEnabled = !config.durabilityAlertEnabled;
                    b.setMessage(alertLabel());
                })
                .bounds(weaponsX, rowY(3), COL_W, 20)
                .build());
        addRenderableWidget(Button.builder(shieldLabel(), b -> {
                    config.shieldEnabled = !config.shieldEnabled;
                    b.setMessage(shieldLabel());
                })
                .bounds(weaponsX, rowY(4), COL_W, 20)
                .build());

        // ---- Totem of Undying column (left) ----
        addRenderableWidget(onOffButton(totemX, rowY(0),
                () -> config.totemEnabled, v -> config.totemEnabled = v));
        addRenderableWidget(new ThicknessSlider(totemX, rowY(1), COL_W, 20,
                config.totemThickness, v -> config.totemThickness = v));
        totemColorBox = addColorRow(totemX, config.totemColorHex, OutlineConfig.DEFAULT_TOTEM_COLOR_HEX,
                v -> config.totemColorHex = v);
        // ---- Shared RGB row (single control for BOTH groups, centered above Done) ----
        // The two groups run off one synchronised clock, so a single mode + speed drives both; the
        // setters mirror into the totem fields (OutlineConfig#sanitize keeps them mirrored too).
        addRenderableWidget(rainbowButton(width / 2 - COL_W / 2, rowY(5),
                () -> config.rainbowMode, v -> {
                    config.rainbowMode = v;
                    config.totemRainbowMode = v;
                }));
        addRenderableWidget(new SpeedSlider(width / 2 - COL_W / 2, rowY(6), COL_W, 20,
                config.rainbowSpeed, v -> {
                    config.rainbowSpeed = v;
                    config.totemRainbowSpeed = v;
                }));

        addRenderableWidget(Button.builder(displayModeLabel(), b -> {
                    config.displayMode = OutlineConfig.DISPLAY_ALL.equals(config.displayMode)
                            ? OutlineConfig.DISPLAY_SELF : OutlineConfig.DISPLAY_ALL;
                    b.setMessage(displayModeLabel());
                })
                .bounds(width / 2 - COL_W / 2, rowY(7), COL_W, 20)
                .build());

        addRenderableWidget(Button.builder(
                        Component.translatable("screen.custom_glow_enchantment_outline.config.whitelist"),
                        b -> WhitelistScreen.open(this))
                .bounds(width / 2 - COL_W / 2, rowY(8), COL_W, 20)
                .build());

        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
                .bounds(width / 2 - 100, rowY(9), 200, 20)
                .build());
    }

    private Component displayModeLabel() {
        return Component.translatable("screen.custom_glow_enchantment_outline.config.display_mode",
                Component.translatable("screen.custom_glow_enchantment_outline.display." + config.displayMode));
    }

    private interface StringGetter {
        String get();
    }

    private interface BoolGetter {
        boolean get();
    }

    private Button onOffButton(int x, int y, BoolGetter get, Consumer<Boolean> set) {
        return Button.builder(enabledLabel(get.get()), b -> {
                    set.accept(!get.get());
                    b.setMessage(enabledLabel(get.get()));
                })
                .bounds(x, y, COL_W, 20)
                .build();
    }

    private Button rainbowButton(int x, int y, StringGetter get, Consumer<String> set) {
        return Button.builder(rainbowLabel(get.get()), b -> {
                    set.accept(OutlineConfig.RAINBOW_OFF.equals(get.get())
                            ? OutlineConfig.RAINBOW_GLOBAL : OutlineConfig.RAINBOW_OFF);
                    b.setMessage(rainbowLabel(get.get()));
                })
                .bounds(x, y, COL_W, 20)
                .build();
    }

    /** Hex box (registered) + picker button (opens {@link ColorPickerScreen}) + reset button; the
     *  frame + "Color:" label are drawn in {@link #extractBackground}/{@link #extractRenderState}. */
    private HexEditBox addColorRow(int colX, String initial, String defaultHex, Consumer<String> set) {
        HexEditBox box = new HexEditBox(font, colX + COLOR_FRAME_X + 6, rowY(COLOR_ROW) + 6, 44, 8,
                Component.literal("Color"));
        box.setBordered(false);
        box.setMaxLength(7);
        box.setValue(initial);
        box.setTextColor(HEX_COLOR_COMPLETE);
        // 26.1.2 validates the newly inserted substring (normally one character), not always the
        // complete value. Accept a single hex digit when the existing value already starts with
        // '#', while retaining the strict whole-value validation for setValue/paste.
        box.setFilter(s -> {
            if (s.isEmpty() || HEX_TYPING_FILTER.matcher(s).matches()) {
                return true;
            }
            if (s.length() == 1) {
                char c = s.charAt(0);
                return c == '#' || (box.getValue().startsWith("#") && Character.digit(c, 16) >= 0);
            }
            return false;
        });
        box.setResponder(value -> {
            boolean complete = HEX_COMPLETE.matcher(value).matches();
            box.setTextColor(complete ? HEX_COLOR_COMPLETE : HEX_COLOR_INCOMPLETE);
            if (complete) {
                set.accept(value.toUpperCase(Locale.ROOT));
            }
        });
        addRenderableWidget(box);
        // box::setValue fires the responder above (validate + live-write) exactly like typing,
        // so the picked color applies immediately and the field reflects it once the popup closes.
        addRenderableWidget(new IconButton(colX + COLOR_PICKER_X, rowY(COLOR_ROW), COLOR_PICKER_SIZE,
                b -> ColorPickerScreen.open(this, box.getValue(), box::setValue)));
        addRenderableWidget(Button.builder(
                        Component.translatable("screen.custom_glow_enchantment_outline.config.reset_color"),
                        b -> box.setValue(defaultHex))
                .bounds(colX + COLOR_RESET_X, rowY(COLOR_ROW), COLOR_RESET_W, 20)
                .build());
        return box;
    }

    /** 5-level thickness slider (levels 1..5, per-group tiers -- see
     *  {@link OutlineConfig#weaponsLevelThicknessPixels} / {@link OutlineConfig#totemLevelThicknessPixels})
     *  -- replaces the old 3-way style cycle button, which had no way to express the two in-between
     *  tiers. The underlying thickness is still a fixed per-level texture-pixel fraction (not a
     *  free float); the slider's 5 stops are simply the only 5 values it can land on. Detented via
     *  an override of {@link AbstractSliderButton#setValue}, which is now the single choke point
     *  the base class routes both drag updates and construction-adjacent calls through in 26.1.2 --
     *  snapping there (rather than in {@code applyValue()}) guarantees the handle always lands on
     *  a stop no matter which path changed it. */
    private static final class ThicknessSlider extends AbstractSliderButton {

        private final Consumer<Integer> apply;

        ThicknessSlider(int x, int y, int w, int h, int initialLevel, Consumer<Integer> apply) {
            super(x, y, w, h, Component.empty(), (Mth.clamp(initialLevel, 1, 5) - 1) / 4.0);
            this.apply = apply;
            updateMessage();
        }

        private int level() {
            return 1 + (int) Math.round(value * 4.0);
        }

        private static double snappedValueFor(double v) {
            int lvl = 1 + (int) Math.round(v * 4.0);
            return (Mth.clamp(lvl, 1, 5) - 1) / 4.0;
        }

        @Override
        protected void setValue(double v) {
            // Snap to the nearest of the 5 stops before handing off to the base implementation,
            // which clamps, updates the field, and (if it actually changed) calls applyValue()
            // then updateMessage() -- so every caller of setValue (drag, keyPressed) is detented
            // for free.
            super.setValue(snappedValueFor(v));
        }

        @Override
        protected void updateMessage() {
            setMessage(thicknessLabel(level()));
        }

        @Override
        protected void applyValue() {
            apply.accept(level());
        }

        @Override
        public boolean keyPressed(KeyEvent event) {
            int dir = event.key() == GLFW.GLFW_KEY_RIGHT ? 1 : event.key() == GLFW.GLFW_KEY_LEFT ? -1 : 0;
            if (dir != 0) {
                setValue((Mth.clamp(level() + dir, 1, 5) - 1) / 4.0);
                return true;
            }
            return super.keyPressed(event);
        }
    }

    /** RGB animation speed, 1..100% (50% = the effect's historical fixed speed). */
    private static final class SpeedSlider extends AbstractSliderButton {

        private final Consumer<Float> apply;

        SpeedSlider(int x, int y, int w, int h, float initial, Consumer<Float> apply) {
            super(x, y, w, h, Component.empty(), (Math.min(Math.max(initial, 0.01f), 1.0f) - 0.01f) / 0.99f);
            this.apply = apply;
            updateMessage();
        }

        private float speed() {
            return 0.01f + (float) value * 0.99f;
        }

        @Override
        protected void updateMessage() {
            setMessage(Component.translatable("screen.custom_glow_enchantment_outline.config.rainbow_speed",
                    String.format(Locale.ROOT, "%.0f%%", speed() * 100f)));
        }

        @Override
        protected void applyValue() {
            apply.accept(speed());
        }
    }

    private static Component enabledLabel(boolean on) {
        return Component.translatable("screen.custom_glow_enchantment_outline.config.outline_enabled",
                on ? Component.translatable("options.on") : Component.translatable("options.off"));
    }

    /** Level 1/3/5 show their old thin/thick/large name; the two in-between stops (2/4, which
     *  never had names) just show their number. */
    private static Component thicknessLabel(int level) {
        // Named levels 1..5: Wire / Thin / Regular / Thick / Chunky (thinnest -> thickest), applied
        // by slider position (same names on both the weapons and totem columns).
        return Component.translatable("screen.custom_glow_enchantment_outline.config.thickness",
                Component.translatable("screen.custom_glow_enchantment_outline.thickness." + Mth.clamp(level, 1, 5)));
    }

    private static Component rainbowLabel(String mode) {
        return Component.translatable("screen.custom_glow_enchantment_outline.config.rainbow",
                Component.translatable("screen.custom_glow_enchantment_outline.rainbow." + mode));
    }

    private Component alertLabel() {
        return Component.translatable("screen.custom_glow_enchantment_outline.config.alert",
                config.durabilityAlertEnabled
                        ? Component.translatable("options.on") : Component.translatable("options.off"));
    }

    private Component shieldLabel() {
        return Component.translatable("screen.custom_glow_enchantment_outline.config.shield",
                config.shieldEnabled
                        ? Component.translatable("options.on") : Component.translatable("options.off"));
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (colorBox.keyPressed(event) || totemColorBox.keyPressed(event)) {
            return true;
        }
        return super.keyPressed(event);
    }

    /** Character input is not reliably routed through the screen's separately tracked focused
     *  child in 26.1.2. Each EditBox still checks its own focus, so forwarding to both is safe. */
    @Override
    public boolean charTyped(CharacterEvent event) {
        if (colorBox.charTyped(event) || totemColorBox.charTyped(event)) {
            return true;
        }
        return super.charTyped(event);
    }

    @Override
    public void onClose() {
        config.save();
        super.onClose();
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTick) {
        extractTransparentBackground(guiGraphics);
        // Framed boxes behind the hex color fields (drawn here, BEFORE the widget pass, so the
        // fields' text stays on top -- filling after super.render() would paint over it).
        int boxY = rowY(COLOR_ROW);
        for (int colX : new int[]{leftColX(), rightColX()}) {
            int boxX = colX + COLOR_FRAME_X;
            guiGraphics.fill(boxX, boxY, boxX + COLOR_FRAME_W, boxY + COLOR_FRAME_H, 0xFF000000);
            guiGraphics.outline(boxX, boxY, COLOR_FRAME_W, COLOR_FRAME_H, 0xFFFFFFFF);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        int top = top();
        graphics.centeredText(font, title, width / 2, top - ROW_PITCH + 4, 0xFFFFFFFF);
        // Columns swapped: Totem on the left, Weapons/Tools on the right.
        graphics.centeredText(font,
                Component.translatable("screen.custom_glow_enchantment_outline.config.section.totem"),
                leftColX() + COL_W / 2, top + 6, 0xFFFFFFFF);
        graphics.centeredText(font,
                Component.translatable("screen.custom_glow_enchantment_outline.config.section.weapons"),
                rightColX() + COL_W / 2, top + 6, 0xFFFFFFFF);
        Component colorLabel = Component.translatable("screen.custom_glow_enchantment_outline.config.color");
        graphics.text(font, colorLabel, leftColX(), rowY(COLOR_ROW) + 6, 0xFFFFFFFF, false);
        graphics.text(font, colorLabel, rightColX(), rowY(COLOR_ROW) + 6, 0xFFFFFFFF, false);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
