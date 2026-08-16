package com.mouba.custom_glow_enchantment_outline.client;

import net.minecraft.client.renderer.texture.SpriteContents;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The 2D path: traces the pixel silhouette of a flat item texture and hands it to
 * {@link OutlineTracer}, which emits the rim quads. This is the same boundary detection vanilla's
 * own {@code ItemModelGenerator} uses to build a "generated" item's paper-doll edge geometry,
 * reused here through {@link SpriteContents#isTransparent} so the outline hugs the real silhouette
 * instead of approximating it with 3D transforms on the existing model -- scaling or extruding the
 * model's EXISTING geometry (earlier attempts) either distorts asymmetric shapes around a shared
 * pivot, or risks the enlarged copy overdrawing the item's own faces. The traced rectangles sit in
 * the empty space just outside the real pixels, so there is nothing to distort or overdraw.
 * <p>
 * Items whose model is real 3D geometry (3D resource packs) do not come through here at all: see
 * {@link ModelOutline}, which traces the model itself.
 * <p>
 * Coordinates are emitted in the same 0..16 "generated item" model space {@code ItemModelGenerator}
 * itself uses, so the quads can be submitted alongside the real item with no extra transform
 * beyond what {@code ItemRenderer#render} already applies (see {@code mixin.ItemRendererMixin}).
 */
public final class OutlineSilhouette {

    /** The item's own paper-doll layer spans Z 7.5..8.5; the outline's base Z bounds sit 0.05px
     *  inside its faces, and {@link #compute} wraps beyond them by the resolved thickness (the
     *  square rim-tube profile of the user-validated working build). */
    public static final float ITEM_MIN_Z = 7.55F;
    public static final float ITEM_MAX_Z = 8.45F;

    /** How far (texture pixels) each bar bites INWARD past the silhouette boundary, in addition to
     *  its outward thickness. This sliver hides inside the item's opaque slab and exists so the
     *  bar's inner wall is not exactly coplanar with the item's own edge wall -- coplanar walls
     *  z-fight, while a hairline outward gap would let the background peek through instead. */
    private static final float INSET = 0.02F;

    /** A box in the item's own 0..16 model space. */
    public record Quad(float x1, float y1, float x2, float y2, float z1, float z2) {
    }

    private record CacheKey(SpriteContents sprite, float thickness) {
    }

    /** Tracing a sprite costs O(width x height x 4) and runs on every frame the item is held.
     *  Harmless at 16x, but a 256x pack means 65k pixels rescanned per frame per held item -- the
     *  density support below makes this cache mandatory, not an optimisation. Keyed by sprite
     *  identity (atlas sprites are stable until a resource reload) plus thickness (the weapons and
     *  totem groups ask for different ones). */
    private static final Map<CacheKey, List<Quad>> CACHE = new ConcurrentHashMap<>();

    private OutlineSilhouette() {
    }

    /** The tracer speaks axis-aligned boxes; {@link Hull} exists for the 3D paths, which this
     *  version does not wire in yet -- its renderer is written around axis-aligned boxes. */
    public static List<Hull> toHulls(List<Quad> quads) {
        List<Hull> hulls = new java.util.ArrayList<>(quads.size());
        for (Quad quad : quads) {
            hulls.add(Hull.ofBox(quad));
        }
        return hulls;
    }

    /** Dropped on resource reload: sprites are rebuilt, so every entry describes a dead object --
     *  and, worse, the previous pack's geometry. */
    public static void clearCache() {
        CACHE.clear();
    }

    /**
     * Resolution compensation for high-res resource packs. Thickness is authored in TEXTURE pixels
     * and later multiplied by {@code unitX = 16 / width} to reach model space, so on a 64x pack the
     * rim would come out four times thinner than vanilla -- a hairline. Scaling it by
     * {@code width / 16} cancels that exactly, keeping the rim's apparent thickness constant.
     * <p>
     * Capped at x16 (256x textures) as specified; past that the rim thins out again, which is
     * accepted. Deliberately NOT clamped at the low end: on an 8x pack the un-clamped 0.5 factor is
     * what preserves vanilla thickness, whereas clamping it to 1 would make the rim twice too thick.
     */
    public static float densityFactor(int textureWidth) {
        return Math.min(textureWidth / 16.0F, 16.0F);
    }

    public static List<Quad> build(SpriteContents sprite, float thicknessPixels) {
        return CACHE.computeIfAbsent(new CacheKey(sprite, thicknessPixels),
                key -> compute(key.sprite(), key.thickness()));
    }

    private static List<Quad> compute(SpriteContents sprite, float thicknessPixels) {
        int width = sprite.width();
        int height = sprite.height();
        int frame = sprite.getUniqueFrames().isEmpty() ? 0 : sprite.getUniqueFrames().getInt(0);
        float unitX = 16.0F / width;
        float unitY = 16.0F / height;
        // Density compensation first, then conversion to model units: the rim is authored in
        // texture pixels but emitted in model space. Width is the reference, never height: an
        // animated texture stacks its frames vertically.
        float thickness = thicknessPixels * densityFactor(width) * unitX;
        float inset = INSET * unitX;
        return OutlineTracer.trace(
                width, height,
                // Texture row 0 is the TOP; the tracer's row 0 is the BOTTOM.
                (col, row) -> !sprite.isTransparent(frame, col, height - 1 - row),
                0.0F, 0.0F, unitX, unitY,
                thickness, inset,
                ITEM_MIN_Z - thickness, ITEM_MAX_Z + thickness);
    }
}
