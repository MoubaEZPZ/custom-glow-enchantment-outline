package com.mouba.custom_glow_enchantment_outline;

import com.mouba.custom_glow_enchantment_outline.client.CustomGlowEnchantmentOutlineClient;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;

/** Common entrypoint. This mod is 100% client-side (a held-item outline renderer, see
 *  {@code neoforge.mods.toml}'s {@code side="CLIENT"} dependency declarations) -- there is nothing
 *  to register on a dedicated server, so this class only exists to satisfy FML's {@code @Mod}
 *  contract and delegate to the client entrypoint under the standard {@code Dist.CLIENT} guard. */
@Mod(CustomGlowEnchantmentOutline.MODID)
public class CustomGlowEnchantmentOutline {

    public static final String MODID = "custom_glow_enchantment_outline";

    public CustomGlowEnchantmentOutline(IEventBus modEventBus, ModContainer modContainer, Dist dist) {
        if (dist == Dist.CLIENT) {
            CustomGlowEnchantmentOutlineClient.init(modEventBus);
        }
    }
}
