package com.mouba.custom_glow_enchantment_outline.client;

import net.minecraft.world.item.ItemDisplayContext;
import org.joml.Vector3fc;

/**
 * The display scale of the item currently being submitted, caught by {@code ItemTransformMixin}
 * just before vanilla applies it.
 * <p>
 * It is what makes the rim come out the same width ON SCREEN whatever the item: thickness is
 * authored in model space, and vanilla scales the whole item by this transform afterwards, so a
 * block (0.375) would otherwise wear a rim less than half the width of a tool's (0.85). Render
 * thread only, like everything else on this path.
 */
public final class DisplayScale {

    /** Vanilla's own scales for {@code item/handheld} -- the family every weapon and tool uses,
     *  and the look this mod's thickness was tuned against. */
    private static final float REFERENCE_THIRD_PERSON = 0.85F;
    private static final float REFERENCE_FIRST_PERSON = 0.68F;

    private static float current = 1.0F;

    private DisplayScale() {
    }

    public static void set(Vector3fc scale) {
        current = (scale.x() + scale.y() + scale.z()) / 3.0F;
    }

    /**
     * How much to grow the rim so it ends up the same width on screen. Clamped because the factor
     * is only as sane as the model: a mod shipping a display scale near zero would otherwise ask
     * for an enormous rim.
     */
    public static float factor(ItemDisplayContext context) {
        float scale = current;
        if (!(scale > 0.01F)) { // also catches NaN
            return 1.0F;
        }
        float reference = context.firstPerson() ? REFERENCE_FIRST_PERSON : REFERENCE_THIRD_PERSON;
        return net.minecraft.util.Mth.clamp(reference / scale, 0.25F, 4.0F);
    }
}
