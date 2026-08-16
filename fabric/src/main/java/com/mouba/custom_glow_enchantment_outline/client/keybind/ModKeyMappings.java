package com.mouba.custom_glow_enchantment_outline.client.keybind;

import com.mouba.custom_glow_enchantment_outline.CustomGlowEnchantmentOutline;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

/** F7 opens {@code OutlineConfigScreen}. In 1.21.11 the keybind category is a
 *  {@link KeyMapping.Category} (record over an {@link Identifier}, registered via the
 *  {@code RegisterKeyMappingsEvent}), not a plain lang-key string. */
public final class ModKeyMappings {

    public static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(
            Identifier.fromNamespaceAndPath(CustomGlowEnchantmentOutline.MODID, "main"));

    public static final KeyMapping OPEN_CONFIG = new KeyMapping(
            "key." + CustomGlowEnchantmentOutline.MODID + ".open_config",
            InputConstants.Type.KEYSYM,
            InputConstants.KEY_F7,
            CATEGORY
    );

    private ModKeyMappings() {
    }

    /** Loading this class registers both the category and the mapping in vanilla 26.1.2. */
    public static void init() {
    }
}
