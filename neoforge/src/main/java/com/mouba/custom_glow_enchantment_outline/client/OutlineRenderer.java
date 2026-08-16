package com.mouba.custom_glow_enchantment_outline.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mouba.custom_glow_enchantment_outline.util.OutlineConfig;
import com.mouba.custom_glow_enchantment_outline.util.RainbowColor;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

import java.util.List;

/**
 * Solid-color outline traced along the item's own texture silhouette (see
 * {@link OutlineSilhouette}), rendered as small boxes hugging that silhouette with NORMAL depth
 * testing into the main framebuffer. The item itself always repaints over it (see
 * the hull render type (COLOR_WRITE, no depth write)), so the outline can never cover the item model.
 */
public final class OutlineRenderer {

    /** 26.2 hand ordering: original item, outline, then an exact native item repaint. */
    public static final int HAND_OUTLINE_ORDER = 1000;
    public static final int HAND_REPAINT_ORDER = 2000;

    /** Remaining-durability fraction at/below which the alert overrides the normal color. */
    private static final float ALERT_THRESHOLD = 0.02f;
    /** Full fade-in + fade-out cycle length for the durability alert, in milliseconds. */
    private static final long ALERT_FADE_PERIOD_MS = 1200L;
    private static final int ALERT_COLOR_RGB = 0xFF0000;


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
    /** When true, the mod uses Minecraft's NATIVE glowing-outline post-process (submit the item with
     *  a non-zero {@code outlineColor} + {@code FrameGraphSetupEvent.enableOutlineProcessing()})
     *  instead of drawing its own outline geometry -- a clean opaque edge that works under Iris. The
     *  custom-geometry path (hull/eyes/deferred replay) is gated OFF while this is set. */
    public static final boolean NATIVE_OUTLINE = false;

    /** The single ARGB color to feed Minecraft's native item outline (RGB/alert-aware, full alpha).
     *  The native outline is one flat color, so the vertical-RGB gradient collapses to one color. */
    public static int outlineColorArgb(ItemStack stack) {
        return colorAt(stack, 8.0f, 1.0f);
    }

    public static boolean shouldOutline(ItemStack stack, ItemDisplayContext context) {
        // Skip during Iris's shadow pass: it re-renders the held item from the sun's POV, so
        // outlining/capturing there would replay sun-space matrices as displaced ghosts in the
        // main pass. Every outline hook gates on this method, so one guard here covers them all.
        if (IrisCompat.isShadowPass()) {
            return false;
        }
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
        return OutlineConfig.INSTANCE.whitelistAllows(itemId(stack),
                EnchantmentHelper.hasAnyEnchantments(stack));
    }

    /** {@code "minecraft:diamond_pickaxe"} -- the form the whitelist is written in. */
    public static String itemId(ItemStack stack) {
        return net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    public static float thicknessPixels(ItemStack stack) {
        return isTotem(stack)
                ? OutlineConfig.INSTANCE.totemThicknessPixels()
                : OutlineConfig.INSTANCE.thicknessPixels();
    }

    /** Hardcoded outline geometry for the custom-renderer items (trident/shield), or an empty
     *  list otherwise. Routed through this class deliberately: referencing {@code TridentOutline}/
     *  {@code ShieldOutline} DIRECTLY from {@code LayerRenderStateMixin} (a mixin on the vanilla
     *  inner class {@code ItemStackRenderState$LayerRenderState}) threw NoClassDefFoundError --
     *  those classes were never loaded elsewhere and that context couldn't trigger their load;
     *  OutlineRenderer is already loaded, so it can reference them as ordinary same-classloader
     *  classes. */
    public static List<Hull> specialOutlineQuads(ItemStack stack) {
        float t = thicknessPixels(stack);
        if (stack.is(net.minecraft.world.item.Items.TRIDENT)) {
            return TridentOutline.build(t);
        }
        if (stack.is(net.minecraft.world.item.Items.SHIELD)) {
            return ShieldOutline.build(t);
        }
        return List.of();
    }

    /** Submits the outline rim into the 1.21.11 submit-node collector. {@code poseStack} is the
     *  model-space pose the item's baked quads render in ({@code ItemTransform.apply} already did
     *  the -0.5 + display transform); {@link OutlineSilhouette} emits 0..16 geometry, so only the
     *  /16 model->block scale remains. {@code submitCustomGeometry} snapshots the pose, so the
     *  {@code pushPose/popPose} bracket is safe. Colors resolved per vertex at flush time. */
    public static void submitOutline(
            OrderedSubmitNodeCollector collector, PoseStack poseStack, ItemStack stack,
            List<Hull> outlineQuads) {
        poseStack.pushPose();
        poseStack.scale(1.0f / 16.0f, 1.0f / 16.0f, 1.0f / 16.0f);
        collector.submitCustomGeometry(poseStack, HullRenderTypes.hull(), (pose, consumer) -> {
            for (Hull q : outlineQuads) {
                box(consumer, pose, stack, 1.0f, q);
            }
        });
        poseStack.popPose();
    }

    /**
     * First-person 26.2 path: submit an opaque BASIC_COLOR hull to order -1 of the same hand
     * storage Iris will flush. The real item remains at order 0 and is therefore guaranteed to be
     * rendered over the hull in the same framebuffer and rendering phase.
     */
    public static void submitHandOutline(
            OrderedSubmitNodeCollector collector, PoseStack poseStack, ItemStack stack,
            List<Hull> outlineQuads) {
        poseStack.pushPose();
        poseStack.scale(1.0f / 16.0f, 1.0f / 16.0f, 1.0f / 16.0f);
        collector.submitCustomGeometry(poseStack, HullRenderTypes.shaderColor(true), (pose, consumer) -> {
            for (Hull q : outlineQuads) {
                boxShaderColor(consumer, pose, stack, 1.0f, q);
            }
        });
        poseStack.popPose();
    }

    /**
     * First-person SHADER path (the fix for the see-through/fogged outline in 26.2): SUBMIT the
     * outline as custom geometry into the very {@code SubmitNodeCollection} Iris flushes for the hand,
     * BEFORE the item submits. It is then drawn by the feature dispatcher DURING {@code executeSolid}
     * -- inside Iris' HAND_SOLID phase -- so it lands in the OPAQUE, depth-writing solid gbuffer (not
     * the translucent overlay state a post-flush immediate draw hits, which Complementary fogs and
     * alpha-blends). {@code shaderColor(true)} writes depth so atmospheric fog treats it as the near
     * hand surface. A FLAT quad a hair BEHIND the item's front plane: no 3D side faces to bleed over
     * the item, and the later-submitted item wins by draw order, staying in front.
     * <p>
     * This reproduces the PIXEL-PERFECT third-person recipe (which the result must match) in two
     * submits, both BEFORE the item:
     * <ul>
     *   <li>COLOR: the FULL 3D silhouette box with NO depth write ({@code shaderColor(false)}). Because
     *       it writes no depth, the native item -- submitted right after at order 0 -- paints over it
     *       by draw order alone wherever the item is (including where the box's front protrusion
     *       projects over the item at the steep first-person angle), so the item stays fully in front
     *       and the hull is never pushed back ("reculé") the way a capped/depth-writing box was.
     *   <li>DEPTH: a stamp FLATTENED to each bar's mid-Z plane (behind the item's front). It sits on
     *       the silhouette bars OUTSIDE the item, giving the border a near depth so later fog/water
     *       composites don't bleed through (the see-through-over-fog artifact), while never occluding
     *       the nearer item.
     * </ul>
     */
    /**
     * First-person SHADER outline, the DETERMINISTIC fix. Submits the hull + depth stamp at
     * {@code order(-1)} of the SubmitNodeCollector Iris flushes for the hand, while the native item
     * stays at order 0. {@code FeatureRenderDispatcher.executeSolid} iterates {@code getSubmitsPerOrder}
     * in SORTED order, so order -1 (the hull) is drawn entirely BEFORE order 0 (the item) -- the item
     * therefore paints over the hull and stays in front, guaranteed. (Within a single order the phase
     * draws by feature-type id and batches custom geometry by render type in HashMap order, so
     * same-order submit sequence can NOT control hull-vs-item; the order split is what makes it
     * reliable.) The hull writes NO depth ({@code shaderColor(false)}), so the item is never blocked;
     * the flattened depth stamp gives the border a near depth so fog/water don't bleed through.
     */
    public static void submitHandOutlineOrdered(
            net.minecraft.client.renderer.SubmitNodeCollector collector, PoseStack poseStack,
            ItemStack stack, List<Hull> outlineQuads) {
        OrderedSubmitNodeCollector ordered = collector.order(-1);
        poseStack.pushPose();
        poseStack.scale(1.0f / 16.0f, 1.0f / 16.0f, 1.0f / 16.0f);
        ordered.submitCustomGeometry(poseStack, HullRenderTypes.shaderColor(false), (pose, consumer) -> {
            for (Hull q : outlineQuads) {
                boxShaderColor(consumer, pose, stack, 1.0f, q);
            }
        });
        ordered.submitCustomGeometry(poseStack, HullRenderTypes.depth(), (pose, consumer) -> {
            for (Hull q : outlineQuads) {
                float zm = (q.minZ() + q.maxZ()) * 0.5f;
                consumer.addVertex(pose, q.minX(), q.minY(), zm).setColor(-1);
                consumer.addVertex(pose, q.minX(), q.maxY(), zm).setColor(-1);
                consumer.addVertex(pose, q.maxX(), q.maxY(), zm).setColor(-1);
                consumer.addVertex(pose, q.maxX(), q.minY(), zm).setColor(-1);
            }
        });
        poseStack.popPose();
    }

    public static void submitHandOutlineFlat(
            OrderedSubmitNodeCollector collector, PoseStack poseStack, ItemStack stack,
            List<Hull> outlineQuads) {
        poseStack.pushPose();
        poseStack.scale(1.0f / 16.0f, 1.0f / 16.0f, 1.0f / 16.0f);
        collector.submitCustomGeometry(poseStack, HullRenderTypes.shaderColor(false), (pose, consumer) -> {
            for (Hull q : outlineQuads) {
                boxShaderColor(consumer, pose, stack, 1.0f, q);
            }
        });
        collector.submitCustomGeometry(poseStack, HullRenderTypes.depth(), (pose, consumer) -> {
            for (Hull q : outlineQuads) {
                float zm = (q.minZ() + q.maxZ()) * 0.5f;
                consumer.addVertex(pose, q.minX(), q.minY(), zm).setColor(-1);
                consumer.addVertex(pose, q.minX(), q.maxY(), zm).setColor(-1);
                consumer.addVertex(pose, q.maxX(), q.maxY(), zm).setColor(-1);
                consumer.addVertex(pose, q.maxX(), q.minY(), zm).setColor(-1);
            }
        });
        poseStack.popPose();
    }

    /** Depth-only stamp of the outline, FLATTENED to each box's mid-Z plane, submitted right after
     *  {@link #submitOutline} in the same (order -1) bucket. Water, clouds and entities drawn later
     *  depth-fail behind it (fixing the "outline transparent through water/entities" bleed), while
     *  the held item -- whose front face is nearer than the mid plane -- still wins the depth test
     *  and stays in front. Flattening to one plane per bar (instead of the protruding 3D box)
     *  keeps the stamp from ever poking in front of the item. Color is masked off by the pipeline. */
    public static void submitDepth(
            OrderedSubmitNodeCollector collector, PoseStack poseStack,
            List<Hull> outlineQuads) {
        poseStack.pushPose();
        poseStack.scale(1.0f / 16.0f, 1.0f / 16.0f, 1.0f / 16.0f);
        collector.submitCustomGeometry(poseStack, HullRenderTypes.depth(), (pose, consumer) -> {
            for (Hull q : outlineQuads) {
                float zm = (q.minZ() + q.maxZ()) * 0.5f;
                consumer.addVertex(pose, q.minX(), q.minY(), zm).setColor(-1);
                consumer.addVertex(pose, q.minX(), q.maxY(), zm).setColor(-1);
                consumer.addVertex(pose, q.maxX(), q.maxY(), zm).setColor(-1);
                consumer.addVertex(pose, q.maxX(), q.minY(), zm).setColor(-1);
            }
        });
        poseStack.popPose();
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
        return ARGB.color(Mth.clamp(alpha, 0, 255), (rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF);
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

    /** The mod's hull render type, used by {@link #submitOutline} and by {@code OutlineDeferred}'s
     *  replay. Under a shader pack the SAME custom hull is used -- it renders because the replay is
     *  issued while an Iris world-rendering phase is active (see OutlineDeferred), not because of the
     *  render type. */
    public static net.minecraft.client.renderer.rendertype.RenderType hullRenderType() {
        return HullRenderTypes.hull();
    }

    // ---- SHADER-MODE render types (Iris-wrapped vanilla types; the custom hull/depth pipelines are
    // never wrapped by Iris -> invisible under a shader pack, regardless of when they're drawn). ----

    /** 1x1 white texture: eyes()/entitySolid() sample Sampler0 and multiply by the vertex color, so
     *  a white texel makes the output equal the outline color. */
    private static final net.minecraft.resources.Identifier WHITE_TEXTURE =
            net.minecraft.resources.Identifier.fromNamespaceAndPath(
                    com.mouba.custom_glow_enchantment_outline.CustomGlowEnchantmentOutline.MODID,
                    "textures/white.png");

    /** The mod's 1x1 white texture, for opaque shader render types that sample Sampler0 and multiply
     *  by the vertex color (e.g. the first-person hand-cutout outline path in {@code OutlineDeferred}). */
    public static net.minecraft.resources.Identifier whiteTexture() {
        return WHITE_TEXTURE;
    }

    /** FLAT quad per silhouette bar (ENTITY format) for the first-person shader outline drawn through
     *  a vanilla ITEM_ENTITY_TARGET render type: white UV so the SOLID per-vertex outline color comes
     *  through, FULL_BRIGHT, and -- crucially -- a CAMERA-FACING normal (0,0,1, toward the item's
     *  front plane), matching the item's own front faces so Complementary's directional shading leaves
     *  it bright instead of darkening a (0,1,0) up-facing quad. Placed a hair behind the item front so
     *  it loses the depth test where it grazes the item. */
    public static void boxFlatItemColor(VertexConsumer c, PoseStack.Pose pose, ItemStack stack,
            Hull q) {
        float z = OutlineSilhouette.ITEM_MAX_Z - 0.05f;
        evItem(c, pose, stack, q.minX(), q.minY(), z); evItem(c, pose, stack, q.minX(), q.maxY(), z);
        evItem(c, pose, stack, q.maxX(), q.maxY(), z); evItem(c, pose, stack, q.maxX(), q.minY(), z);
    }

    private static void evItem(VertexConsumer c, PoseStack.Pose pose, ItemStack stack,
            float x, float y, float z) {
        c.addVertex(pose, x, y, z).setColor(colorAt(stack, y, 1.0f)).setUv(0, 0)
                .setOverlay(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY)
                .setLight(net.minecraft.util.LightCoordsUtil.FULL_BRIGHT)
                .setNormal(pose, 0, 0, 1);
    }

    /** Emissive rim as a single FLAT frame at the item's front plane, NEW_ENTITY. The shader hull
     *  disables culling, so one quad is visible from both sides; emitting a reversed duplicate here
     *  would make shader packs that override blending accumulate twice on every segment. */
    public static void boxFlatGlow(VertexConsumer c, PoseStack.Pose pose, ItemStack stack,
            Hull q, float scale) {
        float z = OutlineSilhouette.ITEM_MAX_Z - 0.05f;
        ev(c, pose, stack, q.minX(), q.minY(), z, scale); ev(c, pose, stack, q.minX(), q.maxY(), z, scale);
        ev(c, pose, stack, q.maxX(), q.maxY(), z, scale); ev(c, pose, stack, q.maxX(), q.minY(), z, scale);
    }

    /** One unlit POSITION_COLOR plane on the front of an outline bar. Used by the additive
     *  LIGHTNING halo: one quad only, so there are no rear faces or internal vertices to reveal. */
    public static void boxFlatShaderColor(VertexConsumer c, PoseStack.Pose pose, ItemStack stack,
            Hull q, float rgbScale) {
        float z = q.maxZ();
        c.addVertex(pose, q.minX(), q.minY(), z).setColor(scaledColorAt(stack, q.minY(), 1.0f, rgbScale));
        c.addVertex(pose, q.minX(), q.maxY(), z).setColor(scaledColorAt(stack, q.maxY(), 1.0f, rgbScale));
        c.addVertex(pose, q.maxX(), q.maxY(), z).setColor(scaledColorAt(stack, q.maxY(), 1.0f, rgbScale));
        c.addVertex(pose, q.maxX(), q.minY(), z).setColor(scaledColorAt(stack, q.minY(), 1.0f, rgbScale));
    }

    /** Shader FIRST-PERSON hull face: a single FLAT POSITION_COLOR quad per silhouette bar, placed a
     *  hair BEHIND the item's own front plane ({@link OutlineSilhouette#ITEM_MAX_Z} - 0.05), NOT at
     *  the protruding {@code z2}. Two things this fixes vs the 3D box / the front-plane flat under
     *  Iris' deferred compositing at the steep first-person angle: (1) being flat, it has no side
     *  faces to bleed over the item's interior; (2) being behind the item's front, it LOSES the depth
     *  test wherever the silhouette bar grazes the item edge, so the item stays in front, while over
     *  the world/arm (no item there) it's nearer and still draws -- a clean border that never covers
     *  the item. The shader hull disables culling, so one quad is two-sided. */
    public static void boxFlatShaderColorBehind(VertexConsumer c, PoseStack.Pose pose, ItemStack stack,
            Hull q, float rgbScale) {
        float z = OutlineSilhouette.ITEM_MAX_Z - 0.05f;
        c.addVertex(pose, q.minX(), q.minY(), z).setColor(scaledColorAt(stack, q.minY(), 1.0f, rgbScale));
        c.addVertex(pose, q.minX(), q.maxY(), z).setColor(scaledColorAt(stack, q.maxY(), 1.0f, rgbScale));
        c.addVertex(pose, q.maxX(), q.maxY(), z).setColor(scaledColorAt(stack, q.maxY(), 1.0f, rgbScale));
        c.addVertex(pose, q.maxX(), q.minY(), z).setColor(scaledColorAt(stack, q.minY(), 1.0f, rgbScale));
    }

    /** Emissive glow layer for the outline under a shader pack -- fullbright, no shading, no depth
     *  write. Iris renders eyes bright (it's the spider/enderman-eyes layer). */
    public static net.minecraft.client.renderer.rendertype.RenderType eyesType() {
        return net.minecraft.client.renderer.rendertype.RenderTypes.eyes(WHITE_TEXTURE);
    }

    /** DEPTH-ONLY layer for the outline DEPTH STAMP under a shader pack: {@code waterMask} has
     *  {@code colorWrite=false} (writes Z, draws NOTHING), so it's invisible -- unlike entitySolid,
     *  whose opaque color showed as a flat slab over the item. Its depth is what makes water/clouds/
     *  fog (composited later, depth-tested) respect the outline. POSITION format only. */
    public static net.minecraft.client.renderer.rendertype.RenderType stampType() {
        return net.minecraft.client.renderer.rendertype.RenderTypes.waterMask();
    }

    /** eyes vertex (NEW_ENTITY): color (scaled) + white uv + NO_OVERLAY + FULL_BRIGHT + a UNIFORM
     *  normal (0,1,0 for every face -- eyes ignores cardinal lighting anyway, but keeping it uniform
     *  guarantees no per-face brightness variation). {@code scale} dims the emissive color so
     *  stacked passes stay opaque without blowing out the bloom. */
    private static void ev(VertexConsumer consumer, PoseStack.Pose pose, ItemStack stack,
            float x, float y, float z, float scale) {
        int c = colorAt(stack, y, 1.0f);
        int a = (c >>> 24) & 0xFF;
        int r = Math.round(((c >> 16) & 0xFF) * scale);
        int g = Math.round(((c >> 8) & 0xFF) * scale);
        int b = Math.round((c & 0xFF) * scale);
        consumer.addVertex(pose, x, y, z).setColor(net.minecraft.util.ARGB.color(a, r, g, b)).setUv(0, 0)
                .setOverlay(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY)
                .setLight(net.minecraft.util.LightCoordsUtil.FULL_BRIGHT)
                .setNormal(pose, 0, 1, 0);
    }

    /** Full 6-face 3D box in NEW_ENTITY format (shader-mode COLOR through {@link #eyesType()}), with
     *  the emissive color dimmed by {@code scale}. */
    public static void boxEntity(VertexConsumer c, PoseStack.Pose pose, ItemStack stack,
            Hull hull, float scale) {
        for (int[] face : Hull.FACES) {
            for (int corner : face) {
                ev(c, pose, stack, hull.x(corner), hull.y(corner), hull.z(corner), scale);
            }
        }
    }

    /** OPAQUE BASE (legacy shader experiment): a SINGLE FLAT quad per
     *  bar at the item's FRONT plane (two-sided), NOT a 3D box. A box shows its protruding faces in
     *  front of the item (item not in front) and Complementary shades each geometric face separately
     *  (the box structure becomes visible); a single flat quad has no protrusion (the halo sits
     *  outside the item, never over the body) and one face (uniform color). At the item's front
     *  plane it stays aligned with the item at any angle (a back-plane flatten detached as a
     *  "floating" duplicate). */
    public static void boxBaseFlat(VertexConsumer c, PoseStack.Pose pose, ItemStack stack,
            Hull q, float scale) {
        float z = OutlineSilhouette.ITEM_MAX_Z - 0.05f; // at the item's front, a hair behind it
        ev(c, pose, stack, q.minX(), q.minY(), z, scale); ev(c, pose, stack, q.minX(), q.maxY(), z, scale);
        ev(c, pose, stack, q.maxX(), q.maxY(), z, scale); ev(c, pose, stack, q.maxX(), q.minY(), z, scale);
        ev(c, pose, stack, q.maxX(), q.minY(), z, scale); ev(c, pose, stack, q.maxX(), q.maxY(), z, scale);
        ev(c, pose, stack, q.minX(), q.maxY(), z, scale); ev(c, pose, stack, q.minX(), q.minY(), z, scale);
    }

    /** One bar FLATTENED to its mid-Z plane, TWO-SIDED, POSITION format (shader-mode DEPTH STAMP
     *  through {@link #stampType()} = waterMask, which writes Z only). Mid plane sits behind the
     *  item's front face -> the nearer item wins the depth test (stays in front); clouds/weather
     *  (farther) depth-fail behind it. */
    public static void boxStampFlat(VertexConsumer c, PoseStack.Pose pose, Hull q) {
        float zm = (q.minZ() + q.maxZ()) * 0.5f;
        c.addVertex(pose, q.minX(), q.minY(), zm); c.addVertex(pose, q.minX(), q.maxY(), zm);
        c.addVertex(pose, q.maxX(), q.maxY(), zm); c.addVertex(pose, q.maxX(), q.minY(), zm);
        c.addVertex(pose, q.maxX(), q.minY(), zm); c.addVertex(pose, q.maxX(), q.maxY(), zm);
        c.addVertex(pose, q.minX(), q.maxY(), zm); c.addVertex(pose, q.minX(), q.minY(), zm);
    }

    /** One full 6-face box (in the item's own 0..16 model space) through {@code pose} --
     *  deliberately UNSHADED, but colored PER VERTEX (by each vertex's own height) so gradient
     *  modes interpolate smoothly across faces. Public so {@code OutlineDeferred} can bake the
     *  same boxes into a replay mesh. */
    public static void box(VertexConsumer consumer, PoseStack.Pose pose, ItemStack stack, float alphaScale,
            Hull q) {
        boxScaled(consumer, pose, stack, alphaScale, 1.0f, q, q.maxZ());
    }

    /** Full 3D POSITION_COLOR box for Iris' unlit LIGHTNING program. RGB is reduced without
     *  changing alpha: the volume therefore stays opaque while its emissive bloom remains
     *  restrained. */
    public static void boxShaderColor(VertexConsumer consumer, PoseStack.Pose pose, ItemStack stack,
            float rgbScale, Hull q) {
        boxScaled(consumer, pose, stack, 1.0f, rgbScale, q, q.maxZ());
    }

    /** Same box as {@link #box}, EXCEPT the front face Z is clamped so the hull can never
     *  protrude past the item's own front plane. Used ONLY by the first-person no-redraw replay
     *  ({@code OutlineDeferred#finishHandAfterItem}): since the native hand item is no longer
     *  redrawn there (it stays in place with its own glint), the hull's front-face protrusion --
     *  which at the steep first-person angle projects over the item body and used to win the
     *  depth test against the redrawn item -- must instead sit a hair BEHIND the item's real front
     *  face so the still-visible native item wins depth where they overlap, leaving only the
     *  surrounding border of the hull showing. */
    public static void boxCappedFront(VertexConsumer consumer, PoseStack.Pose pose, ItemStack stack,
            float alphaScale, Hull q) {
        boxScaled(consumer, pose, stack, alphaScale, 1.0f, q, cappedZ2(q));
    }

    /** {@link #boxShaderColor}, with the same front-Z cap as {@link #boxCappedFront}. Used by the
     *  shader-mode first-person no-redraw replay. */
    public static void boxShaderColorCappedFront(VertexConsumer consumer, PoseStack.Pose pose, ItemStack stack,
            float rgbScale, Hull q) {
        boxScaled(consumer, pose, stack, 1.0f, rgbScale, q, cappedZ2(q));
    }

    /** The effective front-face Z for the capped first-person hand hull: never past the item's
     *  own front plane ({@link OutlineSilhouette#ITEM_MAX_Z}, less a hair of margin). */
    private static float cappedZ2(Hull q) {
        return Math.min(q.maxZ(), OutlineSilhouette.ITEM_MAX_Z - 0.1f);
    }

    /** The six faces of the hull, each corner's Z clamped to {@code maxZ}. For a hull that IS an
     *  axis-aligned box this draws exactly the box the pre-1.2.0 code drew (clamping z2), and for a
     *  3D pack's rotated cuboid it keeps the real corners instead of a bounding box. */
    private static void boxScaled(VertexConsumer consumer, PoseStack.Pose pose, ItemStack stack,
            float alphaScale, float rgbScale, Hull hull, float maxZ) {
        for (int[] face : Hull.FACES) {
            quad(consumer, pose, stack, alphaScale, rgbScale,
                    hull.x(face[0]), hull.y(face[0]), Math.min(hull.z(face[0]), maxZ),
                    hull.x(face[1]), hull.y(face[1]), Math.min(hull.z(face[1]), maxZ),
                    hull.x(face[2]), hull.y(face[2]), Math.min(hull.z(face[2]), maxZ),
                    hull.x(face[3]), hull.y(face[3]), Math.min(hull.z(face[3]), maxZ));
        }
    }

    private static void boxBounds(VertexConsumer consumer, PoseStack.Pose pose, ItemStack stack,
            float alphaScale, float rgbScale,
            float x1, float y1, float z1, float x2, float y2, float z2) {
        quad(consumer, pose, stack, alphaScale, rgbScale, x1, y1, z1, x1, y2, z1, x1, y2, z2, x1, y1, z2); // -X
        quad(consumer, pose, stack, alphaScale, rgbScale, x2, y1, z2, x2, y2, z2, x2, y2, z1, x2, y1, z1); // +X
        quad(consumer, pose, stack, alphaScale, rgbScale, x1, y1, z1, x1, y1, z2, x2, y1, z2, x2, y1, z1); // -Y
        quad(consumer, pose, stack, alphaScale, rgbScale, x1, y2, z2, x1, y2, z1, x2, y2, z1, x2, y2, z2); // +Y
        quad(consumer, pose, stack, alphaScale, rgbScale, x2, y1, z1, x2, y2, z1, x1, y2, z1, x1, y1, z1); // -Z
        quad(consumer, pose, stack, alphaScale, rgbScale, x1, y1, z2, x1, y2, z2, x2, y2, z2, x2, y1, z2); // +Z
    }

    private static void quad(
            VertexConsumer consumer, PoseStack.Pose pose, ItemStack stack, float alphaScale, float rgbScale,
            float x1, float y1, float z1, float x2, float y2, float z2,
            float x3, float y3, float z3, float x4, float y4, float z4) {
        consumer.addVertex(pose, x1, y1, z1).setColor(scaledColorAt(stack, y1, alphaScale, rgbScale));
        consumer.addVertex(pose, x2, y2, z2).setColor(scaledColorAt(stack, y2, alphaScale, rgbScale));
        consumer.addVertex(pose, x3, y3, z3).setColor(scaledColorAt(stack, y3, alphaScale, rgbScale));
        consumer.addVertex(pose, x4, y4, z4).setColor(scaledColorAt(stack, y4, alphaScale, rgbScale));
    }

    private static int scaledColorAt(ItemStack stack, float y, float alphaScale, float rgbScale) {
        int color = colorAt(stack, y, alphaScale);
        if (rgbScale == 1.0f) {
            return color;
        }
        return ARGB.color(
                (color >>> 24) & 0xFF,
                Math.round(((color >> 16) & 0xFF) * rgbScale),
                Math.round(((color >> 8) & 0xFF) * rgbScale),
                Math.round((color & 0xFF) * rgbScale));
    }

}
