package com.mouba.custom_glow_enchantment_outline.client.screen;

import com.mojang.blaze3d.platform.NativeImage;
import com.mouba.custom_glow_enchantment_outline.CustomGlowEnchantmentOutline;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;

import java.util.Locale;
import java.util.function.Consumer;

/**
 * WYSIWYG color-picker popup opened by the color-row's {@code IconButton}: a single HSV gradient
 * panel (hue sweeps left->right, black -> pure hue -> white sweeps top->bottom) built ONCE into a
 * dynamic texture in {@link #init()}. Clicking inside the panel samples that exact pixel's color
 * via {@link #colorAt} -- the SAME formula used to paint the texture, so the color handed back
 * always matches what's under the cursor -- and hands it to the caller live; the popup stays open
 * so the user can keep sampling. Clicking outside the panel closes it. No widgets: the whole
 * interaction is the one {@link #mouseClicked} override.
 */
public class ColorPickerScreen extends Screen {

    private static final int PANEL_W = 192;
    private static final int PANEL_H = 128;
    private static final int SWATCH_SIZE = 20;
    private static final int SWATCH_GAP = 10;

    private final Screen parent;
    private final Consumer<String> onPick;

    private int panelX;
    private int panelY;
    private Identifier gradientTexture;
    private int lastPickedRgb = -1;

    private ColorPickerScreen(Screen parent, String initialHex, Consumer<String> onPick) {
        super(Component.translatable("screen.custom_glow_enchantment_outline.config.pick_color"));
        this.parent = parent;
        this.onPick = onPick;
        this.lastPickedRgb = parseHexOrNegative(initialHex);
    }

    public static void open(Screen parent, String initialHex, Consumer<String> onPick) {
        Minecraft.getInstance().setScreenAndShow(new ColorPickerScreen(parent, initialHex, onPick));
    }

    private static int parseHexOrNegative(String hex) {
        try {
            return hex != null && hex.matches("#[0-9a-fA-F]{6}") ? Integer.parseInt(hex.substring(1), 16) : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    @Override
    protected void init() {
        panelX = (width - PANEL_W) / 2;
        panelY = (height - PANEL_H) / 2;
        gradientTexture = buildGradientTexture();
    }

    /** Builds the gradient ONCE into a {@link NativeImage}, wraps it in a {@link DynamicTexture}
     *  (whose constructor uploads it to the GPU immediately) and registers it under a fresh
     *  Identifier -- released again in {@link #onClose()}. */
    private Identifier buildGradientTexture() {
        NativeImage image = new NativeImage(NativeImage.Format.RGBA, PANEL_W, PANEL_H, false);
        for (int y = 0; y < PANEL_H; y++) {
            float v = y / (float) (PANEL_H - 1);
            for (int x = 0; x < PANEL_W; x++) {
                float u = x / (float) (PANEL_W - 1);
                int rgb = colorAt(u, v);
                int r = (rgb >> 16) & 0xFF;
                int g = (rgb >> 8) & 0xFF;
                int b = rgb & 0xFF;
                // NativeImage packs ABGR, NOT RGBA -- blue and red are swapped vs. the usual order.
                image.setPixelABGR(x, y, (0xFF << 24) | (b << 16) | (g << 8) | r);
            }
        }
        Identifier id = Identifier.fromNamespaceAndPath(
                CustomGlowEnchantmentOutline.MODID, "dynamic/color_picker_gradient");
        // (label supplier, image) -- the constructor itself uploads the image to the GPU.
        Minecraft.getInstance().getTextureManager()
                .register(id, new DynamicTexture(() -> "custom_glow_color_picker", image));
        return id;
    }

    /** THE shared color mapping -- used for both the texture fill above and the click sampling
     *  below, so a click always returns exactly the color under the cursor. u/v both in [0,1]:
     *  hue sweeps 0..360 degrees across x; down y, the top half goes black -> pure hue (full
     *  saturation, ramping value) and the bottom half goes pure hue -> white (full value, ramping
     *  saturation down). */
    private static int colorAt(float u, float v) {
        float hue = 360f * u;
        float s;
        float val;
        if (v <= 0.5f) {
            s = 1.0f;
            val = 2f * v;
        } else {
            val = 1.0f;
            s = 2f * (1f - v);
        }
        return hsvToRgb(hue, s, val);
    }

    private static int hsvToRgb(float hueDeg, float s, float v) {
        float h = hueDeg % 360f;
        if (h < 0f) {
            h += 360f;
        }
        float c = v * s;
        float x = c * (1f - Math.abs((h / 60f) % 2f - 1f));
        float m = v - c;
        float r1;
        float g1;
        float b1;
        if (h < 60f) {
            r1 = c; g1 = x; b1 = 0f;
        } else if (h < 120f) {
            r1 = x; g1 = c; b1 = 0f;
        } else if (h < 180f) {
            r1 = 0f; g1 = c; b1 = x;
        } else if (h < 240f) {
            r1 = 0f; g1 = x; b1 = c;
        } else if (h < 300f) {
            r1 = x; g1 = 0f; b1 = c;
        } else {
            r1 = c; g1 = 0f; b1 = x;
        }
        int r = Mth.clamp(Math.round((r1 + m) * 255f), 0, 255);
        int g = Mth.clamp(Math.round((g1 + m) * 255f), 0, 255);
        int b = Mth.clamp(Math.round((b1 + m) * 255f), 0, 255);
        return (r << 16) | (g << 8) | b;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mouseX = event.x();
        double mouseY = event.y();
        if (mouseX >= panelX && mouseX < panelX + PANEL_W && mouseY >= panelY && mouseY < panelY + PANEL_H) {
            float u = Mth.clamp((float) (mouseX - panelX) / (PANEL_W - 1), 0f, 1f);
            float v = Mth.clamp((float) (mouseY - panelY) / (PANEL_H - 1), 0f, 1f);
            int rgb = colorAt(u, v);
            lastPickedRgb = rgb;
            onPick.accept(String.format(Locale.ROOT, "#%02X%02X%02X",
                    (rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF));
            return true; // stay open -- let the user re-pick
        }
        onClose();
        return true;
    }

    @Override
    public void onClose() {
        if (gradientTexture != null) {
            Minecraft.getInstance().getTextureManager().release(gradientTexture);
            gradientTexture = null;
        }
        Minecraft.getInstance().setScreenAndShow(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false; // lets the world preview behind the popup
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        extractTransparentBackground(graphics); // world/parent screen stays visible, just dimmed
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        graphics.centeredText(font, title, width / 2, panelY - 14, 0xFFFFFFFF);
        graphics.outline(panelX - 1, panelY - 1, PANEL_W + 2, PANEL_H + 2, 0xFFFFFFFF);
        graphics.blit(RenderPipelines.GUI_TEXTURED, gradientTexture, panelX, panelY, 0f, 0f,
                PANEL_W, PANEL_H, PANEL_W, PANEL_H);
        if (lastPickedRgb >= 0) {
            int swatchX = panelX + PANEL_W + SWATCH_GAP;
            int swatchY = panelY;
            graphics.fill(swatchX, swatchY, swatchX + SWATCH_SIZE, swatchY + SWATCH_SIZE, 0xFF000000 | lastPickedRgb);
            graphics.outline(swatchX, swatchY, SWATCH_SIZE, SWATCH_SIZE, 0xFFFFFFFF);
        }
    }
}
