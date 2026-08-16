package com.mouba.custom_glow_enchantment_outline;

import net.fabricmc.api.ModInitializer;

/** Common entrypoint. This mod is 100% client-side (a held-item outline renderer, see
 *  {@code neoforge.mods.toml}'s {@code side="CLIENT"} dependency declarations) -- there is nothing
 *  to register on a dedicated server, so this class only exists to satisfy FML's {@code @Mod}
 *  contract and delegate to the client entrypoint under the standard {@code Dist.CLIENT} guard. */
public final class CustomGlowEnchantmentOutline implements ModInitializer {

    public static final String MODID = "custom_glow_enchantment_outline";

    @Override
    public void onInitialize() {
        // Client-only mod; kept as a common entrypoint for clean Fabric metadata.
    }
}
