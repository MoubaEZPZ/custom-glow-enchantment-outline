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
 * separate class so the common mod class never references client-only types -- referencing them
 * there (even inside a {@code Dist.CLIENT} check) would cause the JVM to verify the client method
 * bodies at class-link time and crash a dedicated server with a RuntimeDistCleaner error. Not
 * that this mod ships a server variant at all (see {@code mods.toml}'s {@code side="CLIENT"}
 * dependencies), but the pattern is kept for consistency and safety.
 */
public final class CustomGlowEnchantmentOutlineClient {

    private CustomGlowEnchantmentOutlineClient() {
    }

    public static void init(IEventBus modEventBus) {
        modEventBus.addListener(CustomGlowEnchantmentOutlineClient::registerKeyMappings);
        MinecraftForge.EVENT_BUS.addListener(CustomGlowEnchantmentOutlineClient::onClientTick);
        MinecraftForge.EVENT_BUS.addListener(OutlineLatePass::onRenderStage);
    }

    private static void registerKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(ModKeyMappings.OPEN_CONFIG);
    }

    private static void onClientTick(TickEvent.ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        while (ModKeyMappings.OPEN_CONFIG.consumeClick()) {
            if (minecraft.screen == null) {
                OutlineConfigScreen.open();
            }
        }
    }
}
