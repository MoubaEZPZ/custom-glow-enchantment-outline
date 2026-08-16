package com.mouba.custom_glow_enchantment_outline.client.keybind;

import com.mouba.custom_glow_enchantment_outline.CustomGlowEnchantmentOutline;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.neoforged.neoforge.client.settings.KeyConflictContext;

/** F7 opens {@code OutlineConfigScreen}. Own keybind category (rather than reusing vanilla's
 *  "key.categories.misc") so it shows up as its own labeled group in the Controls screen. */
public final class ModKeyMappings {

    private static final String CATEGORY = "key.categories." + CustomGlowEnchantmentOutline.MODID;

    public static final KeyMapping OPEN_CONFIG = new KeyMapping(
            "key." + CustomGlowEnchantmentOutline.MODID + ".open_config",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            InputConstants.KEY_F7,
            CATEGORY
    );

    private ModKeyMappings() {
    }
}
