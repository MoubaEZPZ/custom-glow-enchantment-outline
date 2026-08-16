package com.mouba.custom_glow_enchantment_outline;

import com.mouba.custom_glow_enchantment_outline.client.CustomGlowEnchantmentOutlineClient;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

/** Common entrypoint. This mod is 100% client-side (a held-item outline renderer, see
 *  {@code mods.toml}'s {@code side="CLIENT"} dependency declarations) -- there is nothing to
 *  register on a dedicated server, so this class only delegates to the client entrypoint under
 *  the standard {@code Dist.CLIENT} guard. Referencing the client class only inside a
 *  Dist.CLIENT-safe lambda keeps a dedicated server from verifying client-only method bodies at
 *  class-link time. */
@Mod(CustomGlowEnchantmentOutline.MODID)
public class CustomGlowEnchantmentOutline {

    public static final String MODID = "custom_glow_enchantment_outline";

    public CustomGlowEnchantmentOutline() {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                CustomGlowEnchantmentOutlineClient.init(FMLJavaModLoadingContext.get().getModEventBus()));
    }
}
