package com.mouba.custom_glow_enchantment_outline.client;

import com.mouba.custom_glow_enchantment_outline.client.keybind.ModKeyMappings;
import com.mouba.custom_glow_enchantment_outline.client.screen.OutlineConfigScreen;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * Client-only initialization for the {@code custom_glow_enchantment_outline} mod. Kept in a
 * separate class so the common mod class never references client-only types directly.
 */
public final class CustomGlowEnchantmentOutlineClient implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        KeyBindingHelper.registerKeyBinding(ModKeyMappings.OPEN_CONFIG);
        ClientTickEvents.END_CLIENT_TICK.register(CustomGlowEnchantmentOutlineClient::onClientTick);
        registerCacheInvalidation();
    }

    /** Sprites, baked models and captured renderer geometry are all rebuilt on a resource
     *  reload, so every outline cache would otherwise keep serving the PREVIOUS pack's shapes. */
    private static void registerCacheInvalidation() {
        ResourceManagerHelper.get(PackType.CLIENT_RESOURCES).registerReloadListener(
                new SimpleSynchronousResourceReloadListener() {
                    @Override
                    public ResourceLocation getFabricId() {
                        return new ResourceLocation(
                                com.mouba.custom_glow_enchantment_outline.CustomGlowEnchantmentOutline.MODID,
                                "outline_caches");
                    }

                    @Override
                    public void onResourceManagerReload(ResourceManager manager) {
                        OutlineSilhouette.clearCache();
                        ModelOutline.clearCache();
                        CustomRendererGeometry.clearCache();
                    }
                });
    }

    private static void onClientTick(Minecraft minecraft) {
        while (ModKeyMappings.OPEN_CONFIG.consumeClick()) {
            if (minecraft.screen == null) {
                OutlineConfigScreen.open();
            }
        }
    }
}
