package com.mouba.custom_glow_enchantment_outline.client.screen;

import com.mouba.custom_glow_enchantment_outline.client.widget.HexEditBox;
import com.mouba.custom_glow_enchantment_outline.util.OutlineConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.Locale;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * F7 config menu, two columns of identical controls: LEFT = Weapons/Tools (any enchanted held
 * item), RIGHT = Totem of Undying (its own settings group). Each column: outline On/Off, style
 * (Thin/Thick/Large), color (framed hex box + reset), RGB mode, RGB speed; the weapons column
 * additionally has the durability-alert toggle (the totem has no durability). A plain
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
    private static final int ROW_COUNT = 9;
    private static final int COL_W = 200;
    private static final int COL_GAP = 12;

    // Color row layout, relative to each column's left edge: label at 0 (drawn text), framed
    // hex box, reset button filling the rest of the column width.
    private static final int COLOR_FRAME_X = 42;
    private static final int COLOR_FRAME_W = 72;
    private static final int COLOR_FRAME_H = 20;
    private static final int COLOR_RESET_X = 120;
    private static final int COLOR_RESET_W = 80;
    /** Row index (0-based, under the section-title row) of the color row in both columns. */
    private static final int COLOR_ROW = 2;

    private final OutlineConfig config = OutlineConfig.INSTANCE;

    private HexEditBox colorBox;
    private HexEditBox totemColorBox;

    private OutlineConfigScreen() {
        super(Component.translatable("screen.custom_glow_enchantment_outline.config.title"));
    }

    public static void open() {
        Minecraft.getInstance().setScreen(new OutlineConfigScreen());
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
        int leftX = leftColX();
        int rightX = rightColX();

        // ---- Weapons/Tools column ----
        addRenderableWidget(onOffButton(leftX, rowY(0),
                () -> config.outlineEnabled, v -> config.outlineEnabled = v));
        addRenderableWidget(styleButton(leftX, rowY(1),
                () -> config.outlineStyle, v -> config.outlineStyle = v));
        colorBox = addColorRow(leftX, config.colorHex, OutlineConfig.DEFAULT_COLOR_HEX,
                v -> config.colorHex = v);
        addRenderableWidget(rainbowButton(leftX, rowY(3),
                () -> config.rainbowMode, v -> config.rainbowMode = v));
        addRenderableWidget(new SpeedSlider(leftX, rowY(4), COL_W, 20,
                config.rainbowSpeed, v -> config.rainbowSpeed = v));
        addRenderableWidget(Button.builder(alertLabel(), b -> {
                    config.durabilityAlertEnabled = !config.durabilityAlertEnabled;
                    b.setMessage(alertLabel());
                })
                .bounds(leftX, rowY(5), COL_W, 20)
                .build());
        addRenderableWidget(Button.builder(shieldLabel(), b -> {
                    config.shieldEnabled = !config.shieldEnabled;
                    b.setMessage(shieldLabel());
                })
                .bounds(leftX, rowY(6), COL_W, 20)
                .build());

        // ---- Totem of Undying column ----
        addRenderableWidget(onOffButton(rightX, rowY(0),
                () -> config.totemEnabled, v -> config.totemEnabled = v));
        addRenderableWidget(styleButton(rightX, rowY(1),
                () -> config.totemOutlineStyle, v -> config.totemOutlineStyle = v));
        totemColorBox = addColorRow(rightX, config.totemColorHex, OutlineConfig.DEFAULT_TOTEM_COLOR_HEX,
                v -> config.totemColorHex = v);
        addRenderableWidget(rainbowButton(rightX, rowY(3),
                () -> config.totemRainbowMode, v -> config.totemRainbowMode = v));
        addRenderableWidget(new SpeedSlider(rightX, rowY(4), COL_W, 20,
                config.totemRainbowSpeed, v -> config.totemRainbowSpeed = v));

        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
                .bounds(width / 2 - 100, rowY(7), 200, 20)
                .build());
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

    private Button styleButton(int x, int y, StringGetter get, Consumer<String> set) {
        return Button.builder(styleLabel(get.get()), b -> {
                    set.accept(switch (get.get()) {
                        case OutlineConfig.STYLE_THIN -> OutlineConfig.STYLE_THICK;
                        case OutlineConfig.STYLE_THICK -> OutlineConfig.STYLE_LARGE;
                        default -> OutlineConfig.STYLE_THIN;
                    });
                    b.setMessage(styleLabel(get.get()));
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

    /** Hex box (registered) + reset button; the frame + "Color:" label are drawn in
     *  {@link #renderBackground}/{@link #render}. */
    private HexEditBox addColorRow(int colX, String initial, String defaultHex, Consumer<String> set) {
        HexEditBox box = new HexEditBox(font, colX + COLOR_FRAME_X + 6, rowY(COLOR_ROW) + 6, 60, 8,
                Component.literal("Color"));
        box.setBordered(false);
        box.setMaxLength(7);
        box.setValue(initial);
        box.setTextColor(HEX_COLOR_COMPLETE);
        // NeoForge 26.1.2 validates the newly inserted substring (normally one character), not
        // always the complete value. Accept a single hex digit when the existing value already
        // starts with '#', while retaining the strict whole-value validation for setValue/paste.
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
        addRenderableWidget(Button.builder(
                        Component.translatable("screen.custom_glow_enchantment_outline.config.reset_color"),
                        b -> box.setValue(defaultHex))
                .bounds(colX + COLOR_RESET_X, rowY(COLOR_ROW), COLOR_RESET_W, 20)
                .build());
        return box;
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

    private static Component styleLabel(String style) {
        return Component.translatable("screen.custom_glow_enchantment_outline.config.style",
                Component.translatable("screen.custom_glow_enchantment_outline.style." + style));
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
    public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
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
        graphics.centeredText(font,
                Component.translatable("screen.custom_glow_enchantment_outline.config.section.weapons"),
                leftColX() + COL_W / 2, top + 6, 0xFFFFFFFF);
        graphics.centeredText(font,
                Component.translatable("screen.custom_glow_enchantment_outline.config.section.totem"),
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
