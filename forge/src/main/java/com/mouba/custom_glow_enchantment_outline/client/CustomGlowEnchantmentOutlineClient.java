package com.mouba.custom_glow_enchantment_outline.client;

import com.mouba.custom_glow_enchantment_outline.client.keybind.ModKeyMappings;
import com.mouba.custom_glow_enchantment_outline.client.screen.OutlineConfigScreen;
import net.minecraft.client.Minecraft;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;

/**
 * Client-only initialization for the {@code custom_glow_enchantment_outline} mod. Kept in a
 * separate class so the common mod class never references client-only types directly.
 */
public final class CustomGlowEnchantmentOutlineClient {

    private CustomGlowEnchantmentOutlineClient() {
    }

    public static void init(IEventBus modEventBus) {
        modEventBus.addListener(CustomGlowEnchantmentOutlineClient::registerKeyMappings);
        modEventBus.addListener(CustomGlowEnchantmentOutlineClient::registerReloadListener);
        MinecraftForge.EVENT_BUS.addListener(CustomGlowEnchantmentOutlineClient::onClientTick);
        MinecraftForge.EVENT_BUS.addListener(OutlineLatePass::onRenderStage);
    }

    /** Sprites, baked models and captured renderer geometry are all rebuilt on a resource reload,
     *  so every outline cache would otherwise keep serving the PREVIOUS pack's shapes. */
    private static void registerReloadListener(
            net.minecraftforge.client.event.RegisterClientReloadListenersEvent event) {
        event.registerReloadListener(
                (net.minecraft.server.packs.resources.ResourceManagerReloadListener) manager -> {
                    OutlineSilhouette.clearCache();
                    ModelOutline.clearCache();
                    CustomRendererGeometry.clearCache();
                });
    }

    private static void registerKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(ModKeyMappings.OPEN_CONFIG);
    }

    private static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        while (ModKeyMappings.OPEN_CONFIG.consumeClick()) {
            if (minecraft.screen == null) {
                OutlineConfigScreen.open();
            }
        }
    }
}
