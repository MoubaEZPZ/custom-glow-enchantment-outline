package com.mouba.custom_glow_enchantment_outline.client.screen;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mouba.custom_glow_enchantment_outline.client.widget.HexEditBox;
import com.mouba.custom_glow_enchantment_outline.util.OutlineConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.Locale;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * F7 config menu, two columns of identical controls: LEFT = Weapons/Tools (any enchanted held
 * item), RIGHT = Totem of Undying. 1.19.2 port: the GUI uses PoseStack (no GuiGraphics),
 * {@code new Button(...)} (no Button.builder), and manual box fills (no GuiGraphics.renderOutline);
 * {@code fill}/{@code drawString}/{@code drawCenteredString} are the static GuiComponent methods
 * Screen inherits.
 */
public class OutlineConfigScreen extends Screen {

    private static final Pattern HEX_TYPING_FILTER = Pattern.compile("^#[0-9a-fA-F]{0,6}$");
    private static final Pattern HEX_COMPLETE = Pattern.compile("#[0-9a-fA-F]{6}");
    private static final int HEX_COLOR_INCOMPLETE = 0xFFFF5555;
    private static final int HEX_COLOR_COMPLETE = 0xFFFFFFFF;

    private static final int ROW_PITCH = 24;
    private static final int ROW_COUNT = 9;
    private static final int COL_W = 200;
    private static final int COL_GAP = 12;

    private static final int COLOR_FRAME_X = 42;
    private static final int COLOR_FRAME_W = 72;
    private static final int COLOR_FRAME_H = 20;
    private static final int COLOR_RESET_X = 120;
    private static final int COLOR_RESET_W = 80;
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
        addRenderableWidget(new Button(leftX, rowY(5), COL_W, 20, alertLabel(), b -> {
            config.durabilityAlertEnabled = !config.durabilityAlertEnabled;
            b.setMessage(alertLabel());
        }));
        addRenderableWidget(new Button(leftX, rowY(6), COL_W, 20, shieldLabel(), b -> {
            config.shieldEnabled = !config.shieldEnabled;
            b.setMessage(shieldLabel());
        }));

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

        addRenderableWidget(new Button(width / 2 - 100, rowY(7), 200, 20,
                Component.translatable("gui.done"), b -> onClose()));
    }

    private interface StringGetter {
        String get();
    }

    private interface BoolGetter {
        boolean get();
    }

    private Button onOffButton(int x, int y, BoolGetter get, Consumer<Boolean> set) {
        return new Button(x, y, COL_W, 20, enabledLabel(get.get()), b -> {
            set.accept(!get.get());
            b.setMessage(enabledLabel(get.get()));
        });
    }

    private Button styleButton(int x, int y, StringGetter get, Consumer<String> set) {
        return new Button(x, y, COL_W, 20, styleLabel(get.get()), b -> {
            set.accept(switch (get.get()) {
                case OutlineConfig.STYLE_THIN -> OutlineConfig.STYLE_THICK;
                case OutlineConfig.STYLE_THICK -> OutlineConfig.STYLE_LARGE;
                default -> OutlineConfig.STYLE_THIN;
            });
            b.setMessage(styleLabel(get.get()));
        });
    }

    private Button rainbowButton(int x, int y, StringGetter get, Consumer<String> set) {
        return new Button(x, y, COL_W, 20, rainbowLabel(get.get()), b -> {
            set.accept(OutlineConfig.RAINBOW_OFF.equals(get.get())
                    ? OutlineConfig.RAINBOW_GLOBAL : OutlineConfig.RAINBOW_OFF);
            b.setMessage(rainbowLabel(get.get()));
        });
    }

    /** Hex box (registered) + reset button; the frame + "Color:" label are drawn in render(). */
    private HexEditBox addColorRow(int colX, String initial, String defaultHex, Consumer<String> set) {
        HexEditBox box = new HexEditBox(font, colX + COLOR_FRAME_X + 6, rowY(COLOR_ROW) + 6, 60, 8,
                Component.literal("Color"));
        box.setBordered(false);
        box.setMaxLength(7);
        box.setValue(initial);
        box.setTextColor(HEX_COLOR_COMPLETE);
        box.setFilter(s -> s.isEmpty() || HEX_TYPING_FILTER.matcher(s).matches());
        box.setResponder(value -> {
            boolean complete = HEX_COMPLETE.matcher(value).matches();
            box.setTextColor(complete ? HEX_COLOR_COMPLETE : HEX_COLOR_INCOMPLETE);
            if (complete) {
                set.accept(value.toUpperCase(Locale.ROOT));
            }
        });
        addRenderableWidget(box);
        addRenderableWidget(new Button(colX + COLOR_RESET_X, rowY(COLOR_ROW), COLOR_RESET_W, 20,
                Component.translatable("screen.custom_glow_enchantment_outline.config.reset_color"),
                b -> box.setValue(defaultHex)));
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
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (colorBox.keyPressed(keyCode, scanCode, modifiers)
                || totemColorBox.keyPressed(keyCode, scanCode, modifiers)) {
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        config.save();
        super.onClose();
    }

    @Override
    public void render(PoseStack poseStack, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(poseStack);
        // Framed hex-field boxes (drawn before widgets so the field text stays on top).
        int boxY = rowY(COLOR_ROW);
        for (int colX : new int[]{leftColX(), rightColX()}) {
            int boxX = colX + COLOR_FRAME_X;
            fill(poseStack, boxX, boxY, boxX + COLOR_FRAME_W, boxY + COLOR_FRAME_H, 0xFF000000);
            drawFrame(poseStack, boxX, boxY, COLOR_FRAME_W, COLOR_FRAME_H, 0xFFFFFFFF);
        }
        super.render(poseStack, mouseX, mouseY, partialTick);
        int top = top();
        drawCenteredString(poseStack, font, title, width / 2, top - ROW_PITCH + 4, 0xFFFFFF);
        drawCenteredString(poseStack, font,
                Component.translatable("screen.custom_glow_enchantment_outline.config.section.weapons"),
                leftColX() + COL_W / 2, top + 6, 0xFFFFFF);
        drawCenteredString(poseStack, font,
                Component.translatable("screen.custom_glow_enchantment_outline.config.section.totem"),
                rightColX() + COL_W / 2, top + 6, 0xFFFFFF);
        Component colorLabel = Component.translatable("screen.custom_glow_enchantment_outline.config.color");
        drawString(poseStack, font, colorLabel, leftColX(), rowY(COLOR_ROW) + 6, 0xFFFFFF);
        drawString(poseStack, font, colorLabel, rightColX(), rowY(COLOR_ROW) + 6, 0xFFFFFF);
    }

    /** 1px white frame (1.19.2 has no GuiGraphics.renderOutline). */
    private static void drawFrame(PoseStack poseStack, int x, int y, int w, int h, int color) {
        fill(poseStack, x, y, x + w, y + 1, color);             // top
        fill(poseStack, x, y + h - 1, x + w, y + h, color);     // bottom
        fill(poseStack, x, y, x + 1, y + h, color);             // left
        fill(poseStack, x + w - 1, y, x + w, y + h, color);     // right
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
