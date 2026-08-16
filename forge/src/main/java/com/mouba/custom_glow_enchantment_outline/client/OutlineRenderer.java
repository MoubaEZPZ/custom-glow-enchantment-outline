package com.mouba.custom_glow_enchantment_outline.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mouba.custom_glow_enchantment_outline.util.OutlineConfig;
import com.mouba.custom_glow_enchantment_outline.util.RainbowColor;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * Solid-color outline traced along the item's own texture silhouette (see
 * {@link OutlineSilhouette}), rendered as small boxes hugging that silhouette with NORMAL depth
 * testing into the main framebuffer. The item itself always repaints over it (see
 * {@link #hullRenderType()}'s write-mask notes), so the outline can never cover the item model.
 */
public final class OutlineRenderer {

    /** Remaining-durability fraction at/below which the alert overrides the normal color. */
    private static final float ALERT_THRESHOLD = 0.02f;
    /** Full fade-in + fade-out cycle length for the durability alert, in milliseconds. */
    private static final long ALERT_FADE_PERIOD_MS = 1200L;
    private static final int ALERT_COLOR_RGB = 0xFF0000;


    private static RenderType hullRenderType;

    private OutlineRenderer() {
    }

    public static boolean isHeldContext(ItemTransforms.TransformType context) {
        return context.firstPerson()
                || context == ItemTransforms.TransformType.THIRD_PERSON_LEFT_HAND
                || context == ItemTransforms.TransformType.THIRD_PERSON_RIGHT_HAND;
    }

    /** The totem gets its own settings group and is outlined while held regardless of
     *  enchantments (it can't be enchanted in survival anyway). */
    public static boolean isTotem(ItemStack stack) {
        return stack.is(net.minecraft.world.item.Items.TOTEM_OF_UNDYING);
    }

    /** No camera-type filtering: an earlier iteration blocked THIRD_PERSON contexts while the
     *  camera was first-person, believing that render to be a hidden vanilla ghost pass -- it
     *  blocked legitimate first-person rendering on modded setups (e.g. Punchy re-renders the
     *  first-person arm+item with THIRD_PERSON display contexts), and pure vanilla doesn't render
     *  the player model in first person at all, so there is nothing that needs filtering. */
    public static boolean shouldOutline(ItemStack stack, ItemTransforms.TransformType context) {
        if (!isHeldContext(context) || stack.isEmpty()) {
            return false;
        }
        if (isTotem(stack)) {
            return OutlineConfig.INSTANCE.totemEnabled;
        }
        if (stack.is(net.minecraft.world.item.Items.SHIELD) && !OutlineConfig.INSTANCE.shieldEnabled) {
            return false;
        }
        return OutlineConfig.INSTANCE.outlineEnabled && stack.isEnchanted();
    }

    public static float thicknessPixels(ItemStack stack) {
        return isTotem(stack)
                ? OutlineConfig.INSTANCE.totemThicknessPixels()
                : OutlineConfig.INSTANCE.thicknessPixels();
    }

    public static RenderType hullRenderType() {
        if (hullRenderType == null) {
            // RenderType.create + the RenderStateShard constants are widened to public by the
            // mod's Access Transformer (META-INF/accesstransformer.cfg) -- in 1.20.1 they are
            // package-private/protected. Flat per-vertex color, NO_CULL, alpha-blended (alert),
            // COLOR_WRITE only (no depth write) -- the item repaints over the outline by draw
            // order.
            hullRenderType = RenderType.create(
                    "custom_glow_enchantment_outline_hull",
                    DefaultVertexFormat.POSITION_COLOR,
                    VertexFormat.Mode.QUADS,
                    256,
                    RenderType.CompositeState.builder()
                            .setShaderState(RenderStateShard.POSITION_COLOR_SHADER)
                            .setCullState(RenderStateShard.NO_CULL)
                            .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                            .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                            .createCompositeState(false)
            );
        }
        return hullRenderType;
    }

    /** Submits the outline rim. Colors are resolved per vertex. */
    public static void submitOutline(
            MultiBufferSource bufferSource, PoseStack.Pose pose, ItemStack stack,
            List<OutlineSilhouette.Quad> outlineQuads) {
        VertexConsumer hull = bufferSource.getBuffer(hullRenderType());
        for (OutlineSilhouette.Quad q : outlineQuads) {
            box(hull, pose, stack, 1.0f, q);
        }
    }

    /** The outline color at a given model-space height (settings routed by stack: totem group
     *  or weapons/tools group). The durability alert never touches the ALPHA (translucency
     *  exposed every internal box face of the 3D rim); the fully-opaque outline color is
     *  smoothly LERPED toward alert red and back -- the red fades in and out while the outline
     *  itself never turns transparent (user-preferred over a full disappear/reappear fade). */
    public static int colorAt(ItemStack stack, float modelY, float alphaScale) {
        OutlineConfig config = OutlineConfig.INSTANCE;
        boolean totem = isTotem(stack);
        String mode = totem ? config.totemRainbowMode : config.rainbowMode;
        int rgb;
        if (OutlineConfig.RAINBOW_GLOBAL.equals(mode)) {
            float[] c = (totem ? TOTEM_CLOCK : WEAPONS_CLOCK)
                    .rgb(totem ? config.totemRainbowSpeed : config.rainbowSpeed);
            rgb = ((int) (c[0] * 255f) << 16) | ((int) (c[1] * 255f) << 8) | (int) (c[2] * 255f);
        } else {
            rgb = totem ? config.totemColorRgb() : config.colorRgb();
        }
        if (isAlertActive(stack)) {
            rgb = lerpRgb(rgb, ALERT_COLOR_RGB, fadeFactor());
        }
        return withAlpha(rgb, (int) (255 * alphaScale));
    }

    private static int lerpRgb(int from, int to, float t) {
        int r = (int) Mth.lerp(t, (from >> 16) & 0xFF, (to >> 16) & 0xFF);
        int g = (int) Mth.lerp(t, (from >> 8) & 0xFF, (to >> 8) & 0xFF);
        int b = (int) Mth.lerp(t, from & 0xFF, to & 0xFF);
        return (r << 16) | (g << 8) | b;
    }

    private static final RainbowClock WEAPONS_CLOCK = new RainbowClock();
    private static final RainbowClock TOTEM_CLOCK = new RainbowClock();

    /** Accumulates rainbow phase frame by frame instead of scaling ABSOLUTE time: scaling
     *  absolute epoch millis made the hue JUMP to a random color on every slider change and
     *  compressed the whole slider into a barely-visible 0.02x..2x band. Phase accumulation
     *  keeps the hue continuous while the rate responds live, and the rate curve is exponential:
     *  50% = the historical speed, 100% = 8x faster, 1% = ~8x slower. */
    private static final class RainbowClock {
        private long last = System.currentTimeMillis();
        private double phase = last;

        float[] rgb(float speed) {
            long now = System.currentTimeMillis();
            phase += (now - last) * Math.pow(8.0, (speed - OutlineConfig.DEFAULT_RAINBOW_SPEED) * 2.0);
            last = now;
            return RainbowColor.rgb((long) phase);
        }
    }

    /** Smooth 0 -> 1 -> 0 sine fade for the durability alert. */
    private static float fadeFactor() {
        double phase = (System.currentTimeMillis() % ALERT_FADE_PERIOD_MS) / (double) ALERT_FADE_PERIOD_MS;
        return (float) (0.5 - 0.5 * Math.cos(2.0 * Math.PI * phase));
    }

    /** Public: {@code OutlineLatePass} flattens the replayed geometry the same way. */
    public static boolean isAlertActive(ItemStack stack) {
        return OutlineConfig.INSTANCE.durabilityAlertEnabled && isCriticalDurability(stack);
    }

    private static int withAlpha(int rgb, int alpha) {
        return FastColor.ARGB32.color(Mth.clamp(alpha, 0, 255), (rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF);
    }

    private static boolean isCriticalDurability(ItemStack stack) {
        if (!stack.isDamageableItem()) {
            return false;
        }
        int max = stack.getMaxDamage();
        if (max <= 0) {
            return false;
        }
        float remaining = 1.0f - (float) stack.getDamageValue() / (float) max;
        return remaining <= ALERT_THRESHOLD;
    }

    /** One full 6-face box (in the item's own 0..16 model space) through {@code pose} --
     *  deliberately UNSHADED, but colored PER VERTEX (by each vertex's own height) so gradient
     *  modes interpolate smoothly across faces. */
    private static void box(VertexConsumer consumer, PoseStack.Pose pose, ItemStack stack, float alphaScale,
            OutlineSilhouette.Quad q) {
        float x1 = q.x1(), y1 = q.y1(), z1 = q.z1(), x2 = q.x2(), y2 = q.y2(), z2 = q.z2();
        quad(consumer, pose, stack, alphaScale, x1, y1, z1, x1, y2, z1, x1, y2, z2, x1, y1, z2); // -X
        quad(consumer, pose, stack, alphaScale, x2, y1, z2, x2, y2, z2, x2, y2, z1, x2, y1, z1); // +X
        quad(consumer, pose, stack, alphaScale, x1, y1, z1, x1, y1, z2, x2, y1, z2, x2, y1, z1); // -Y
        quad(consumer, pose, stack, alphaScale, x1, y2, z2, x1, y2, z1, x2, y2, z1, x2, y2, z2); // +Y
        quad(consumer, pose, stack, alphaScale, x2, y1, z1, x2, y2, z1, x1, y2, z1, x1, y1, z1); // -Z
        quad(consumer, pose, stack, alphaScale, x1, y1, z2, x1, y2, z2, x2, y2, z2, x2, y1, z2); // +Z
    }

    private static void quad(
            VertexConsumer consumer, PoseStack.Pose pose, ItemStack stack, float alphaScale,
            float x1, float y1, float z1, float x2, float y2, float z2,
            float x3, float y3, float z3, float x4, float y4, float z4) {
        consumer.vertex(pose.pose(), x1, y1, z1).color(colorAt(stack, y1, alphaScale)).endVertex();
        consumer.vertex(pose.pose(), x2, y2, z2).color(colorAt(stack, y2, alphaScale)).endVertex();
        consumer.vertex(pose.pose(), x3, y3, z3).color(colorAt(stack, y3, alphaScale)).endVertex();
        consumer.vertex(pose.pose(), x4, y4, z4).color(colorAt(stack, y4, alphaScale)).endVertex();
    }
}
