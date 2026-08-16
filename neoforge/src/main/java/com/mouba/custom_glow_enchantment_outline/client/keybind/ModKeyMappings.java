package com.mouba.custom_glow_enchantment_outline.client.keybind;

import com.mouba.custom_glow_enchantment_outline.CustomGlowEnchantmentOutline;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.client.settings.KeyConflictContext;

/** F7 opens {@code OutlineConfigScreen}. In 1.21.11 the keybind category is a
 *  {@link KeyMapping.Category} (record over an {@link Identifier}, registered via the
 *  {@code RegisterKeyMappingsEvent}), not a plain lang-key string. */
public final class ModKeyMappings {

    public static final KeyMapping.Category CATEGORY = new KeyMapping.Category(
            Identifier.fromNamespaceAndPath(CustomGlowEnchantmentOutline.MODID, "main"));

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
