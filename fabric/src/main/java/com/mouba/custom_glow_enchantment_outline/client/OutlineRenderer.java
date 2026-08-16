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
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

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

    public static boolean isHeldContext(ItemDisplayContext context) {
        return context.firstPerson()
                || context == ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                || context == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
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
    public static boolean shouldOutline(ItemStack stack, ItemDisplayContext context) {
        if (!isHeldContext(context) || stack.isEmpty()) {
            return false;
        }
        if (OutlineConfig.DISPLAY_SELF.equals(OutlineConfig.INSTANCE.displayMode)
                && !HeldItemHolder.isLocalPlayer()) {
            return false;
        }
        if (isTotem(stack)) {
            return OutlineConfig.INSTANCE.totemEnabled && whitelisted(stack);
        }
        if (stack.is(net.minecraft.world.item.Items.SHIELD) && !OutlineConfig.INSTANCE.shieldEnabled) {
            return false;
        }
        return OutlineConfig.INSTANCE.outlineEnabled && whitelisted(stack);
    }

    /** The whitelist decides which items are eligible at all; each entry may additionally waive
     *  the enchantment requirement (modded gear that cannot be enchanted, and the totem). */
    private static boolean whitelisted(ItemStack stack) {
        return OutlineConfig.INSTANCE.whitelistAllows(
                itemId(stack), EnchantmentHelper.hasAnyEnchantments(stack));
    }

    /** {@code "minecraft:diamond_pickaxe"} -- the form the whitelist is written in. */
    public static String itemId(ItemStack stack) {
        return net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    /** Vanilla's own display scales for {@code item/handheld} -- the family every weapon and tool
     *  uses, and the look this mod's thickness was tuned against. */
    private static final float REFERENCE_SCALE_THIRD_PERSON = 0.85F;
    private static final float REFERENCE_SCALE_FIRST_PERSON = 0.68F;

    /**
     * How much to grow the rim so it comes out the same width ON SCREEN whatever the item is.
     * <p>
     * Thickness is authored in model space, and vanilla then scales the whole item by its display
     * transform: 0.85 for a tool, 0.55 for a plain item like a diamond or the totem, 0.375 for a
     * block such as the anvil, 1.0 for the trident. Left uncompensated the same setting therefore
     * drew a rim 2.7x thinner on an anvil than on a trident. Dividing by the item's own scale
     * cancels that; the reference is the tool family, so weapons and tools keep the exact look
     * they had and everything else lines up with them.
     * <p>
     * Clamped because the factor is only as sane as the model: a mod shipping a display scale near
     * zero would otherwise ask for an enormous rim.
     */
    public static float displayScaleFactor(BakedModel model, ItemDisplayContext context) {
        org.joml.Vector3f scale = model.getTransforms().getTransform(context).scale;
        float average = (scale.x() + scale.y() + scale.z()) / 3.0F;
        if (!(average > 0.01F)) { // also catches NaN
            return 1.0F;
        }
        float reference = context.firstPerson()
                ? REFERENCE_SCALE_FIRST_PERSON : REFERENCE_SCALE_THIRD_PERSON;
        return Mth.clamp(reference / average, 0.25F, 4.0F);
    }

    public static float thicknessPixels(ItemStack stack) {
        return isTotem(stack)
                ? OutlineConfig.INSTANCE.totemThicknessPixels()
                : OutlineConfig.INSTANCE.thicknessPixels();
    }

    public static RenderType hullRenderType() {
        if (hullRenderType == null) {
            hullRenderType = RenderType.create(
                    "custom_glow_enchantment_outline_hull",
                    DefaultVertexFormat.POSITION_COLOR,
                    VertexFormat.Mode.QUADS,
                    256,
                    RenderType.CompositeState.builder()
                            .setShaderState(RenderStateShard.POSITION_COLOR_SHADER)
                            .setCullState(RenderStateShard.NO_CULL)
                            // Alpha blending kept from the validated build (alpha is always 255
                            // now that the alert lerps color instead of fading alpha -- renders
                            // exactly like the old opaque state).
                            .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                            // COLOR_WRITE (no depth write) + submission through the vanilla
                            // Immediate: its shared fallback buffer flushes BEFORE every fixed
                            // buffer (see MultiBufferSource.Immediate.endBatch), so the item's
                            // own quads always draw AFTER the outline and repaint straight over
                            // it wherever they overlap -- the exact configuration of the
                            // user-validated working build this pipeline was reverted to.
                            .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                            .createCompositeState(false)
            );
        }
        return hullRenderType;
    }

    /** Submits the outline rim. Colors are resolved per vertex. */
    public static void submitOutline(
            MultiBufferSource bufferSource, PoseStack.Pose pose, ItemStack stack,
            List<Hull> hulls) {
        VertexConsumer consumer = bufferSource.getBuffer(hullRenderType());
        for (Hull hull : hulls) {
            box(consumer, pose, stack, 1.0f, hull);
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
            float[] c = RAINBOW_CLOCK.rgb(totem);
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

    private static final RainbowClock RAINBOW_CLOCK = new RainbowClock();

    /** ONE clock shared by both groups. It keeps a phase per group but advances BOTH off a single
     *  timestamp, so whichever group is on screen ticks the other one too. With a clock per group
     *  each phase only advanced while its own item was being rendered, so holding a sword for a
     *  while left the totem's phase behind and the two RGB outlines drifted out of step; sharing the
     *  timestamp keeps equal speeds permanently in phase (different speeds still diverge, which is
     *  what asking for different speeds means).
     *  <p>
     *  Phase is still ACCUMULATED frame by frame rather than scaled from absolute time: scaling
     *  absolute epoch millis made the hue JUMP to a random color on every slider change and
     *  compressed the whole slider into a barely-visible 0.02x..2x band. Accumulation keeps the hue
     *  continuous while the rate responds live, and the rate curve is exponential: 50% = the
     *  historical speed, 100% = 8x faster, 1% = ~8x slower. */
    private static final class RainbowClock {
        private long last = System.currentTimeMillis();
        private double weaponsPhase = last;
        private double totemPhase = last;

        private static double rate(float speed) {
            return Math.pow(8.0, (speed - OutlineConfig.DEFAULT_RAINBOW_SPEED) * 2.0);
        }

        float[] rgb(boolean totem) {
            OutlineConfig config = OutlineConfig.INSTANCE;
            long now = System.currentTimeMillis();
            long delta = now - last;
            if (delta > 0) {
                last = now;
                weaponsPhase += delta * rate(config.rainbowSpeed);
                totemPhase += delta * rate(config.totemRainbowSpeed);
            }
            return RainbowColor.rgb((long) (totem ? totemPhase : weaponsPhase));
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
            Hull hull) {
        for (int[] face : Hull.FACES) {
            quad(consumer, pose, stack, alphaScale,
                    hull.x(face[0]), hull.y(face[0]), hull.z(face[0]),
                    hull.x(face[1]), hull.y(face[1]), hull.z(face[1]),
                    hull.x(face[2]), hull.y(face[2]), hull.z(face[2]),
                    hull.x(face[3]), hull.y(face[3]), hull.z(face[3]));
        }
    }

    private static void quad(
            VertexConsumer consumer, PoseStack.Pose pose, ItemStack stack, float alphaScale,
            float x1, float y1, float z1, float x2, float y2, float z2,
            float x3, float y3, float z3, float x4, float y4, float z4) {
        consumer.addVertex(pose, x1, y1, z1).setColor(colorAt(stack, y1, alphaScale));
        consumer.addVertex(pose, x2, y2, z2).setColor(colorAt(stack, y2, alphaScale));
        consumer.addVertex(pose, x3, y3, z3).setColor(colorAt(stack, y3, alphaScale));
        consumer.addVertex(pose, x4, y4, z4).setColor(colorAt(stack, y4, alphaScale));
    }
}
