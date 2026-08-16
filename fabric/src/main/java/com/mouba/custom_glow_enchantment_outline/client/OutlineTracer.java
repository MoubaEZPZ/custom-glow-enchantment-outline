package com.mouba.custom_glow_enchantment_outline.client;

import java.util.ArrayList;
import java.util.List;

/**
 * The silhouette tracer, extracted from {@link OutlineSilhouette} so both producers can share it:
 * the 2D path feeds it a texture's alpha mask, the 3D path feeds it the XY projection of a baked
 * model. It knows nothing about Minecraft -- which is also what makes it unit-testable.
 * <p>
 * Grid convention: <b>row 0 is the BOTTOM</b>, Y growing up, like model space. The sprite producer
 * flips its rows on the way in, since texture row 0 is the top.
 * <p>
 * The algorithm is vanilla's own {@code ItemModelGenerator} span detection plus the two fixes this
 * mod needs: spans merge only when CONTIGUOUS (vanilla bridges gaps because its edge quads are
 * textured and the bridged texels get alpha-discarded -- flat colour has nothing to discard, so a
 * bridged span draws a bar straight across the item), and every convex corner gets a filler square
 * (two perpendicular bars meet at a single point, which reads as a broken checkerboard along a
 * stair-stepped diagonal).
 */
public final class OutlineTracer {

    /** {@code true} when the cell belongs to the shape. Queried with row 0 = bottom. */
    @FunctionalInterface
    public interface Occupancy {
        boolean solid(int col, int row);
    }

    private enum Facing {
        UP, DOWN, LEFT, RIGHT;

        boolean isHorizontal() {
            return this == UP || this == DOWN;
        }
    }

    private static final class Span {
        final Facing facing;
        final int anchor;
        final int min;
        int max;

        Span(Facing facing, int pos, int anchor) {
            this.facing = facing;
            this.anchor = anchor;
            this.min = pos;
            this.max = pos;
        }
    }

    private OutlineTracer() {
    }

    /**
     * @param cols      grid width in cells
     * @param rows      grid height in cells
     * @param occupancy shape test, row 0 = bottom
     * @param originX   model-space X of the grid's left edge
     * @param originY   model-space Y of the grid's bottom edge
     * @param cellW     model-space width of one cell
     * @param cellH     model-space height of one cell
     * @param thickness outward rim thickness, in model units (already resolved by the caller)
     * @param inset     inward bite, in model units, so the rim's inner wall is not coplanar with
     *                  the shape's own edge wall -- coplanar walls z-fight, while a hairline
     *                  outward gap would let the background peek through
     * @param z1        rim's near Z bound, model space
     * @param z2        rim's far Z bound, model space
     */
    public static List<OutlineSilhouette.Quad> trace(
            int cols, int rows, Occupancy occupancy,
            float originX, float originY, float cellW, float cellH,
            float thickness, float inset, float z1, float z2) {
        List<OutlineSilhouette.Quad> quads = new ArrayList<>();
        for (Span span : collectSpans(cols, rows, occupancy)) {
            quads.add(spanQuad(span, originX, originY, cellW, cellH, thickness, inset, z1, z2));
        }
        addCorners(cols, rows, occupancy, originX, originY, cellW, cellH, thickness, inset, z1, z2, quads);
        return quads;
    }

    private static List<Span> collectSpans(int cols, int rows, Occupancy occupancy) {
        List<Span> spans = new ArrayList<>();
        for (int row = 0; row < rows; row++) {
            for (int col = 0; col < cols; col++) {
                if (!solid(occupancy, cols, rows, col, row)) {
                    continue;
                }
                if (!solid(occupancy, cols, rows, col, row + 1)) {
                    createOrExpand(spans, Facing.UP, col, row);
                }
                if (!solid(occupancy, cols, rows, col, row - 1)) {
                    createOrExpand(spans, Facing.DOWN, col, row);
                }
                if (!solid(occupancy, cols, rows, col - 1, row)) {
                    createOrExpand(spans, Facing.LEFT, row, col);
                }
                if (!solid(occupancy, cols, rows, col + 1, row)) {
                    createOrExpand(spans, Facing.RIGHT, row, col);
                }
            }
        }
        return spans;
    }

    /**
     * {@code pos} advances along the span, {@code anchor} is its fixed coordinate. The scan visits
     * pos in increasing order for any given facing+anchor (horizontal spans advance with the inner
     * loop, vertical ones with the outer), so adjacency is always "one past the current max".
     */
    private static void createOrExpand(List<Span> spans, Facing facing, int pos, int anchor) {
        for (Span span : spans) {
            if (span.facing == facing && span.anchor == anchor && pos == span.max + 1) {
                span.max = pos;
                return;
            }
        }
        spans.add(new Span(facing, pos, anchor));
    }

    private static OutlineSilhouette.Quad spanQuad(
            Span span, float originX, float originY, float cellW, float cellH,
            float thickness, float inset, float z1, float z2) {
        if (span.facing.isHorizontal()) {
            float x1 = originX + span.min * cellW;
            float x2 = originX + (span.max + 1) * cellW;
            if (span.facing == Facing.UP) {
                float y = originY + (span.anchor + 1) * cellH;
                return new OutlineSilhouette.Quad(x1, y - inset, x2, y + thickness, z1, z2);
            }
            float y = originY + span.anchor * cellH;
            return new OutlineSilhouette.Quad(x1, y - thickness, x2, y + inset, z1, z2);
        }
        float y1 = originY + span.min * cellH;
        float y2 = originY + (span.max + 1) * cellH;
        if (span.facing == Facing.LEFT) {
            float x = originX + span.anchor * cellW;
            return new OutlineSilhouette.Quad(x - thickness, y1, x + inset, y2, z1, z2);
        }
        float x = originX + (span.anchor + 1) * cellW;
        return new OutlineSilhouette.Quad(x - inset, y1, x + thickness, y2, z1, z2);
    }

    /**
     * At a CONVEX corner -- a solid cell with empty neighbours in two perpendicular directions --
     * the two straight bars only meet at a point, leaving an empty thickness-square in the
     * diagonal cell. Concave corners need nothing: their bars already overlap.
     */
    private static void addCorners(
            int cols, int rows, Occupancy occupancy,
            float originX, float originY, float cellW, float cellH,
            float thickness, float inset, float z1, float z2, List<OutlineSilhouette.Quad> quads) {
        for (int row = 0; row < rows; row++) {
            for (int col = 0; col < cols; col++) {
                if (!solid(occupancy, cols, rows, col, row)) {
                    continue;
                }
                boolean up = !solid(occupancy, cols, rows, col, row + 1);
                boolean down = !solid(occupancy, cols, rows, col, row - 1);
                boolean left = !solid(occupancy, cols, rows, col - 1, row);
                boolean right = !solid(occupancy, cols, rows, col + 1, row);
                float lx = originX + col * cellW;
                float rx = lx + cellW;
                float by = originY + row * cellH;
                float ty = by + cellH;
                if (up && right) {
                    quads.add(new OutlineSilhouette.Quad(rx - inset, ty - inset, rx + thickness, ty + thickness, z1, z2));
                }
                if (up && left) {
                    quads.add(new OutlineSilhouette.Quad(lx - thickness, ty - inset, lx + inset, ty + thickness, z1, z2));
                }
                if (down && right) {
                    quads.add(new OutlineSilhouette.Quad(rx - inset, by - thickness, rx + thickness, by + inset, z1, z2));
                }
                if (down && left) {
                    quads.add(new OutlineSilhouette.Quad(lx - thickness, by - thickness, lx + inset, by + inset, z1, z2));
                }
            }
        }
    }

    private static boolean solid(Occupancy occupancy, int cols, int rows, int col, int row) {
        return col >= 0 && row >= 0 && col < cols && row < rows && occupancy.solid(col, row);
    }
}
