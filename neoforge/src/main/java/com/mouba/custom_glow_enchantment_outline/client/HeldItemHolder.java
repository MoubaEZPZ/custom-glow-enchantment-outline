package com.mouba.custom_glow_enchantment_outline.client;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;

/**
 * Who is holding the item currently being rendered.
 * <p>
 * The submit path is not told whose item this is; only {@code ItemModelResolver.updateForTopItem}
 * receives the owner, so the mixin parks it here for the duration of the render. That is what lets the "only me"
 * display mode tell the player's own gear from another player's or a mob's.
 * <p>
 * Rendering is single-threaded, and the value is cleared when the call returns, so a plain static
 * field is enough and cheaper than a ThreadLocal.
 */
public final class HeldItemHolder {

    /** Null when the render path did not say whose item this is. */
    private static LivingEntity current;

    private HeldItemHolder() {
    }

    public static void push(LivingEntity entity) {
        current = entity;
    }

    public static void pop() {
        current = null;
    }

    /**
     * Whether the item being drawn belongs to the player at the keyboard. An unknown holder counts
     * as the local player: the paths that leave it unset are the first-person hand and mods
     * re-rendering it, never another entity's gear.
     */
    public static boolean isLocalPlayer() {
        LivingEntity holder = current;
        return holder == null || holder == Minecraft.getInstance().player;
    }
}
