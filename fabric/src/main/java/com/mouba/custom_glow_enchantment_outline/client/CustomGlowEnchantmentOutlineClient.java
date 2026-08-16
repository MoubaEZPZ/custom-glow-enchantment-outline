package com.mouba.custom_glow_enchantment_outline.client;

import com.mouba.custom_glow_enchantment_outline.client.keybind.ModKeyMappings;
import com.mouba.custom_glow_enchantment_outline.client.screen.OutlineConfigScreen;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * Client-only initialization for the {@code custom_glow_enchantment_outline} mod. Kept in a
 * separate class so the common mod class never references client-only types -- referencing them
 * there (even inside a {@code Dist.CLIENT} check) would cause the JVM to verify the client method
 * bodies at class-link time and crash a dedicated server with a RuntimeDistCleaner error. Not
 * that this mod ships a server variant at all (see {@code neoforge.mods.toml}'s
 * {@code side="CLIENT"} dependencies), but the pattern is kept for consistency and safety.
 */
public final class CustomGlowEnchantmentOutlineClient implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        // The KeyMapping constructor self-registers into vanilla's ALL/MAP (so F7 already worked),
        // but the Controls screen lists Options#keyMappings -- only KeyMappingHelper puts it there.
        // (Fabric API renamed KeyBindingHelper -> KeyMappingHelper, keybinding.v1 -> keymapping.v1.)
        ModKeyMappings.init();
        KeyMappingHelper.registerKeyMapping(ModKeyMappings.OPEN_CONFIG);
        ClientTickEvents.END_CLIENT_TICK.register(CustomGlowEnchantmentOutlineClient::onClientTick);
        registerCacheInvalidation();
    }

    /** Sprites and baked models are both rebuilt on a resource reload, so every outline cache
     *  would otherwise keep serving the PREVIOUS pack's shapes -- switching to a 3D or high-res
     *  pack would appear to do nothing until the game restarts. */
    private static void registerCacheInvalidation() {
        ResourceManagerHelper.get(PackType.CLIENT_RESOURCES).registerReloadListener(
                new SimpleSynchronousResourceReloadListener() {
                    @Override
                    public Identifier getFabricId() {
                        return Identifier.fromNamespaceAndPath(
                                com.mouba.custom_glow_enchantment_outline.CustomGlowEnchantmentOutline.MODID,
                                "outline_caches");
                    }

                    @Override
                    public void onResourceManagerReload(ResourceManager manager) {
                        OutlineSilhouette.clearCache();
                        ModelOutline.clearCache();
                    }
                });
    }

    private static void onClientTick(Minecraft minecraft) {
        while (ModKeyMappings.OPEN_CONFIG.consumeClick()) {
            if (minecraft.gui.screen() == null) {
                OutlineConfigScreen.open();
            }
        }
    }
}
