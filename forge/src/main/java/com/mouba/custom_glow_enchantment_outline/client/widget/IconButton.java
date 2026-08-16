package com.mouba.custom_glow_enchantment_outline.client.widget;

import com.mouba.custom_glow_enchantment_outline.CustomGlowEnchantmentOutline;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * A square {@link Button} that draws the normal vanilla button background (so it keeps the
 * hover/focus highlight and click sound for free) with the 16x16 {@code chroma.png} icon blitted
 * centered on top -- the color-row picker button on {@code OutlineConfigScreen}. Extends
 * {@code Button} directly through its protected constructor rather than going through
 * {@code Button.Builder}: the builder has no subclass hook, and this widget needs to override
 * {@code renderWidget} to add the icon on top of the built-in background.
 */
public class IconButton extends Button {

    private static final ResourceLocation CHROMA_TEXTURE = ResourceLocation.fromNamespaceAndPath(
            CustomGlowEnchantmentOutline.MODID, "textures/gui/chroma.png");
    private static final int ICON_SIZE = 16;

    public IconButton(int x, int y, int size, OnPress onPress) {
        super(x, y, size, size, Component.empty(), onPress, DEFAULT_NARRATION);
    }

    @Override
    public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderWidget(graphics, mouseX, mouseY, partialTick);
        // Centered inside the button (offset +2,+2 for a 20x20 button around the 16x16 icon).
        int iconX = getX() + (this.width - ICON_SIZE) / 2;
        int iconY = getY() + (this.height - ICON_SIZE) / 2;
        graphics.blit(CHROMA_TEXTURE, iconX, iconY, 0, 0, ICON_SIZE, ICON_SIZE, ICON_SIZE, ICON_SIZE);
    }
}
