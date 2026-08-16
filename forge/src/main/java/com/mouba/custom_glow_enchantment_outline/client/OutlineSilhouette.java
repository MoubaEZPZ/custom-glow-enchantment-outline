package com.mouba.custom_glow_enchantment_outline.client;

import net.minecraft.client.renderer.texture.TextureAtlasSprite;

import java.util.ArrayList;
import java.util.List;

/**
 * Procedurally traces the pixel silhouette of a flat item texture and returns a set of small
 * rectangles hugging its boundary, offset outward by a configurable thickness -- the same
 * boundary-detection algorithm vanilla's own {@code ItemModelGenerator} uses to build a
 * "generated" item's paper-doll edge geometry (consecutive same-direction boundary pixels are
 * merged into a single "span" instead of one quad per pixel), reused here via
 * {@link TextureAtlasSprite#isTransparent} so the outline exactly hugs the real silhouette instead of
 * approximating it with 3D transforms on the existing model. Scaling/extruding the model's
 * EXISTING geometry (earlier attempts) either distorts asymmetric shapes when scaled around one
 * shared pivot, or risks the enlarged copy overdrawing the real item's own faces when pushed
 * toward the camera -- both hit in testing. Tracing the silhouette directly sidesteps both: the
 * generated rectangles sit in the empty space just outside the real pixels, never overlapping
 * them, so there's nothing to distort or overdraw.
 * <p>
 * Coordinates are returned in the same 0..16 "generated item" model space {@code ItemModelGenerator}
 * itself uses (matching {@link #MIN_Z}/{@link #MAX_Z}, the same depth as the real paper-doll
 * extrusion), so the resulting rectangles can be turned into boxes and submitted directly
 * alongside the real item with no extra transform beyond what {@code ItemRenderer#render} already
 * applies (see {@code mixin.ItemRendererMixin}).
 */
public final class OutlineSilhouette {

    /** The item's own paper-doll layer spans Z 7.5..8.5; the outline's base Z bounds sit 0.05px
     *  inside its faces, and {@link #build} wraps beyond them by the configured thickness (the
     *  square rim-tube profile of the user-validated working build). */
    public static final float ITEM_MIN_Z = 7.55F;
    public static final float ITEM_MAX_Z = 8.45F;

    /** How far (texture pixels) each bar bites INWARD past the silhouette boundary, in addition
     *  to its outward thickness. This sliver is completely hidden inside the item's opaque slab
     *  (the bar's Z-range is strictly inside the item's, see {@link #MIN_Z}), and exists solely
     *  so the bar's inner wall is not exactly coplanar with the item's own edge wall -- coplanar
     *  walls z-fight, and a hairline outward gap would let background peek through instead. */
    private static final float INSET = 0.02F;

    private enum Facing {
        UP(0, -1),
        DOWN(0, 1),
        LEFT(-1, 0),
        RIGHT(1, 0);

        final int xOffset;
        final int yOffset;

        Facing(int xOffset, int yOffset) {
            this.xOffset = xOffset;
            this.yOffset = yOffset;
        }

        boolean isHorizontal() {
            return this == UP || this == DOWN;
        }
    }

    private static final class Span {
        final Facing facing;
        int min;
        int max;
        final int anchor;

        Span(Facing facing, int minMax, int anchor) {
            this.facing = facing;
            this.min = minMax;
            this.max = minMax;
            this.anchor = anchor;
        }

        void expand(int pos) {
            if (pos < min) {
                min = pos;
            } else if (pos > max) {
                max = pos;
            }
        }
    }

    /** A box in the item's own 0..16 model space. */
    public record Quad(float x1, float y1, float x2, float y2, float z1, float z2) {
    }

    private OutlineSilhouette() {
    }

    public static List<Quad> build(TextureAtlasSprite sprite, float thicknessPixels) {
        int width = sprite.getWidth();
        int height = sprite.getHeight();
        List<Span> spans = getSpans(sprite, width, height);
        List<Quad> quads = new ArrayList<>(spans.size());
        float unitX = 16.0F / width;
        float unitY = 16.0F / height;
        // Square rim profile wrapping beyond the item's slab in Z, exactly as in the
        // user-validated working build ("la tout fonctionne") this pipeline was reverted to.
        float z1 = ITEM_MIN_Z - thicknessPixels * unitX;
        float z2 = ITEM_MAX_Z + thicknessPixels * unitX;

        for (Span span : spans) {
            switch (span.facing) {
                case UP -> {
                    float x1 = span.min * unitX;
                    float x2 = (span.max + 1) * unitX;
                    float y = 16.0F - span.anchor * unitY;
                    quads.add(new Quad(x1, y - INSET * unitY, x2, y + thicknessPixels * unitY, z1, z2));
                }
                case DOWN -> {
                    float x1 = span.min * unitX;
                    float x2 = (span.max + 1) * unitX;
                    float y = 16.0F - (span.anchor + 1) * unitY;
                    quads.add(new Quad(x1, y - thicknessPixels * unitY, x2, y + INSET * unitY, z1, z2));
                }
                case LEFT -> {
                    float y1 = 16.0F - (span.max + 1) * unitY;
                    float y2 = 16.0F - span.min * unitY;
                    float x = span.anchor * unitX;
                    quads.add(new Quad(x - thicknessPixels * unitX, y1, x + INSET * unitX, y2, z1, z2));
                }
                case RIGHT -> {
                    float y1 = 16.0F - (span.max + 1) * unitY;
                    float y2 = 16.0F - span.min * unitY;
                    float x = (span.anchor + 1) * unitX;
                    quads.add(new Quad(x - INSET * unitX, y1, x + thicknessPixels * unitX, y2, z1, z2));
                }
            }
        }
        addCorners(sprite, width, height, thicknessPixels, unitX, unitY, z1, z2, quads);
        return quads;
    }

    /** At a CONVEX corner of the silhouette (a solid pixel with transparent neighbors in two
     *  perpendicular directions), the two straight bars only meet at a single point, leaving an
     *  empty thickness-x-thickness square in the diagonal cell -- on a stair-stepped diagonal
     *  edge that reads as a broken checkerboard instead of a continuous rim (confirmed via
     *  screenshot vs the reference pack, whose hand-built models place little corner elements at
     *  every such step). Emits the missing corner square for each of the 4 orientations. Concave
     *  corners need nothing: their two bars already overlap. */
    private static void addCorners(
            TextureAtlasSprite sprite, int width, int height, float thicknessPixels,
            float unitX, float unitY, float z1, float z2, List<Quad> quads) {
        float tx = thicknessPixels * unitX;
        float ty = thicknessPixels * unitY;
        float ix = INSET * unitX;
        float iy = INSET * unitY;
        sprite.getUniqueFrames().forEach(frame -> {
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    if (isTransparent(sprite, frame, x, y, width, height)) {
                        continue;
                    }
                    boolean up = isTransparent(sprite, frame, x, y - 1, width, height);
                    boolean down = isTransparent(sprite, frame, x, y + 1, width, height);
                    boolean left = isTransparent(sprite, frame, x - 1, y, width, height);
                    boolean right = isTransparent(sprite, frame, x + 1, y, width, height);
                    float top = 16.0F - y * unitY;
                    float bottom = 16.0F - (y + 1) * unitY;
                    float lx = x * unitX;
                    float rx = (x + 1) * unitX;
                    if (up && right) {
                        quads.add(new Quad(rx - ix, top - iy, rx + tx, top + ty, z1, z2));
                    }
                    if (up && left) {
                        quads.add(new Quad(lx - tx, top - iy, lx + ix, top + ty, z1, z2));
                    }
                    if (down && right) {
                        quads.add(new Quad(rx - ix, bottom - ty, rx + tx, bottom + iy, z1, z2));
                    }
                    if (down && left) {
                        quads.add(new Quad(lx - tx, bottom - ty, lx + ix, bottom + iy, z1, z2));
                    }
                }
            }
        });
    }

    private static List<Span> getSpans(TextureAtlasSprite sprite, int width, int height) {
        List<Span> spans = new ArrayList<>();
        sprite.getUniqueFrames().forEach(frame -> {
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    boolean solid = !isTransparent(sprite, frame, x, y, width, height);
                    checkTransition(Facing.UP, spans, sprite, frame, x, y, width, height, solid);
                    checkTransition(Facing.DOWN, spans, sprite, frame, x, y, width, height, solid);
                    checkTransition(Facing.LEFT, spans, sprite, frame, x, y, width, height, solid);
                    checkTransition(Facing.RIGHT, spans, sprite, frame, x, y, width, height, solid);
                }
            }
        });
        return spans;
    }

    private static void checkTransition(
            Facing facing, List<Span> spans, TextureAtlasSprite sprite, int frame,
            int x, int y, int width, int height, boolean solid) {
        boolean neighborTransparent = isTransparent(sprite, frame, x + facing.xOffset, y + facing.yOffset, width, height);
        if (solid && neighborTransparent) {
            createOrExpand(spans, facing, x, y);
        }
    }

    private static void createOrExpand(List<Span> spans, Facing facing, int x, int y) {
        int anchor = facing.isHorizontal() ? y : x;
        int pos = facing.isHorizontal() ? x : y;
        // Only merge CONTIGUOUS boundary pixels (the scan visits pos in increasing order for any
        // given facing+anchor, so adjacency is always "== max + 1"). Vanilla's own
        // ItemModelGenerator merges ALL same-row segments even across gaps -- its expand() just
        // widens min/max -- which is harmless there because its edge quads are TEXTURED and the
        // bridged (transparent) texels get alpha-discarded by the cutout shader. Our boxes are
        // flat untextured color with nothing to discard, so bridged spans render as solid bars
        // straight across the item (confirmed in testing: the whole face covered in purple with
        // only scattered texture patches showing through).
        for (Span span : spans) {
            if (span.facing == facing && span.anchor == anchor && pos == span.max + 1) {
                span.expand(pos);
                return;
            }
        }
        spans.add(new Span(facing, pos, anchor));
    }

    private static boolean isTransparent(TextureAtlasSprite sprite, int frame, int x, int y, int width, int height) {
        return x < 0 || y < 0 || x >= width || y >= height || sprite.isTransparent(frame, x, y);
    }
}
