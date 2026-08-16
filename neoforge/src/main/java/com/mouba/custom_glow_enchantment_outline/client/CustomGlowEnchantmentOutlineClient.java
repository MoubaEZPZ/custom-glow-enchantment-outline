package com.mouba.custom_glow_enchantment_outline.client;

import com.mouba.custom_glow_enchantment_outline.client.keybind.ModKeyMappings;
import com.mouba.custom_glow_enchantment_outline.client.screen.OutlineConfigScreen;
import net.minecraft.client.Minecraft;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Client-only initialization for the {@code custom_glow_enchantment_outline} mod. Kept in a
 * separate class so the common mod class never references client-only types -- referencing them
 * there (even inside a {@code Dist.CLIENT} check) would cause the JVM to verify the client method
 * bodies at class-link time and crash a dedicated server with a RuntimeDistCleaner error. Not
 * that this mod ships a server variant at all (see {@code neoforge.mods.toml}'s
 * {@code side="CLIENT"} dependencies), but the pattern is kept for consistency and safety.
 */
public final class CustomGlowEnchantmentOutlineClient {

    private CustomGlowEnchantmentOutlineClient() {
    }

    public static void init(IEventBus modEventBus) {
        modEventBus.addListener(CustomGlowEnchantmentOutlineClient::registerKeyMappings);
        modEventBus.addListener(CustomGlowEnchantmentOutlineClient::addReloadListener);
        NeoForge.EVENT_BUS.addListener(CustomGlowEnchantmentOutlineClient::onClientTick);
        NeoForge.EVENT_BUS.addListener(
                net.neoforged.neoforge.client.event.RenderLevelStageEvent.AfterWeather.class,
                OutlineDeferred::onAfterWeather);
        // NATIVE outline: the glowing-outline post-chain only runs when Minecraft thinks there are
        // glowing entities. Force it on whenever the player holds an item we outline, so the
        // outlineColor we set on the item submit actually gets processed into an edge.
        NeoForge.EVENT_BUS.addListener(
                net.neoforged.neoforge.client.event.FrameGraphSetupEvent.class,
                CustomGlowEnchantmentOutlineClient::onFrameGraphSetup);
    }

    private static void onFrameGraphSetup(net.neoforged.neoforge.client.event.FrameGraphSetupEvent event) {
        if (!OutlineRenderer.NATIVE_OUTLINE) {
            return;
        }
        net.minecraft.client.player.LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        if (heldOutlines(player.getMainHandItem()) || heldOutlines(player.getOffhandItem())) {
            event.enableOutlineProcessing();
        }
    }

    private static boolean heldOutlines(net.minecraft.world.item.ItemStack stack) {
        return OutlineRenderer.shouldOutline(stack, net.minecraft.world.item.ItemDisplayContext.THIRD_PERSON_RIGHT_HAND);
    }

    /** Sprites and baked models are rebuilt on every resource reload, so both outline caches would
     *  otherwise keep serving geometry traced from the PREVIOUS pack -- switching to a 3D or
     *  high-res pack would appear to do nothing until the game restarts. In 1.21.11 the event is
     *  named {@code AddClientReloadListenersEvent} and wants an id alongside the listener. */
    private static void addReloadListener(
            net.neoforged.neoforge.client.event.AddClientReloadListenersEvent event) {
        event.addListener(
                net.minecraft.resources.Identifier.fromNamespaceAndPath(
                        com.mouba.custom_glow_enchantment_outline.CustomGlowEnchantmentOutline.MODID,
                        "outline_caches"),
                (net.minecraft.server.packs.resources.ResourceManagerReloadListener) manager -> {
                    OutlineSilhouette.clearCache();
                    ModelOutline.clearCache();
                });
    }

    private static void registerKeyMappings(RegisterKeyMappingsEvent event) {
        event.registerCategory(ModKeyMappings.CATEGORY);
        event.register(ModKeyMappings.OPEN_CONFIG);
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        while (ModKeyMappings.OPEN_CONFIG.consumeClick()) {
            if (minecraft.screen == null) {
                OutlineConfigScreen.open();
            }
        }
    }
}
