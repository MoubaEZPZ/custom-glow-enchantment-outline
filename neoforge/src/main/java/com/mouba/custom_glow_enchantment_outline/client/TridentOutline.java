package com.mouba.custom_glow_enchantment_outline.client;

import java.util.ArrayList;
import java.util.List;

/**
 * Outline geometry for the trident's in-hand 3D model, which doesn't go through the flat
 * paper-doll pipeline at all ({@code BlockEntityWithoutLevelRenderer} renders a dedicated
 * {@code TridentModel} instead, so {@link OutlineSilhouette}'s texture tracing has nothing to
 * trace). The model's five cubes are fixed vanilla geometry (from {@code TridentModel}'s layer
 * definition, in model-pixel units, Y up):
 * <ul>
 *   <li>pole: (-0.5, 2) to (0.5, 27)</li>
 *   <li>base: (-1.5, 0) to (1.5, 2)</li>
 *   <li>left spike: (-2.5, -3) to (-1.5, 1)</li>
 *   <li>middle spike: (-0.5, -4) to (0.5, 0)</li>
 *   <li>right spike: (1.5, -3) to (2.5, 1)</li>
 * </ul>
 * All Z -0.5..0.5. Everything is aligned to a 1-pixel grid, so the same boundary-tracing rules
 * as the sprite silhouette apply, just on a hardcoded 5x31 occupancy grid (per-cell bars are NOT
 * run-length merged like the sprite path -- adjacent bars simply touch, which renders
 * identically, and the grid is tiny). Quads are emitted in the model's own pixel space; the
 * caller replicates the trident's own render transforms (Y/Z flip + the /16 model-pixel scale).
 */
public final class TridentOutline {

    private static final float INSET = 0.02F;

    public static final int GRID_W = 5;   // x: -2.5 .. 2.5
    public static final int GRID_H = 31;  // y: -4 .. 27
    public static final float ORIGIN_X = -2.5F;
    public static final float ORIGIN_Y = -4.0F;
    private static final float MODEL_MIN_Z = -0.5F;
    private static final float MODEL_MAX_Z = 0.5F;

    /** Both the outline thickness and the (thicker) glow-shell thickness are requested every
     *  frame, so cache per thickness value instead of a single last-used entry. */
    private static final java.util.Map<Float, List<OutlineSilhouette.Quad>> CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();

    private TridentOutline() {
    }

    /** Public occupancy accessor. */
    public static boolean solidAt(int col, int row) {
        return solid(col, row);
    }

    private static boolean solid(int col, int row) {
        if (col < 0 || row < 0 || col >= GRID_W || row >= GRID_H) {
            return false;
        }
        float x = ORIGIN_X + col + 0.5F;
        float y = ORIGIN_Y + row + 0.5F;
        return inBox(x, y, -0.5F, 2.0F, 0.5F, 27.0F)      // pole
                || inBox(x, y, -1.5F, 0.0F, 1.5F, 2.0F)   // base
                || inBox(x, y, -2.5F, -3.0F, -1.5F, 1.0F) // left spike
                || inBox(x, y, -0.5F, -4.0F, 0.5F, 0.0F)  // middle spike
                || inBox(x, y, 1.5F, -3.0F, 2.5F, 1.0F);  // right spike
    }

    private static boolean inBox(float x, float y, float x1, float y1, float x2, float y2) {
        return x > x1 && x < x2 && y > y1 && y < y2;
    }

    public static List<OutlineSilhouette.Quad> build(float t) {
        return CACHE.computeIfAbsent(t, TridentOutline::compute);
    }

    private static List<OutlineSilhouette.Quad> compute(float t) {
        List<OutlineSilhouette.Quad> quads = new ArrayList<>();
        float z1 = MODEL_MIN_Z - t;
        float z2 = MODEL_MAX_Z + t;
        for (int row = 0; row < GRID_H; row++) {
            for (int col = 0; col < GRID_W; col++) {
                if (!solid(col, row)) {
                    continue;
                }
                boolean up = !solid(col, row + 1);
                boolean down = !solid(col, row - 1);
                boolean left = !solid(col - 1, row);
                boolean right = !solid(col + 1, row);
                float x1 = ORIGIN_X + col;
                float x2 = x1 + 1;
                float y1 = ORIGIN_Y + row;
                float y2 = y1 + 1;
                if (up) {
                    quads.add(new OutlineSilhouette.Quad(x1, y2 - INSET, x2, y2 + t, z1, z2));
                }
                if (down) {
                    quads.add(new OutlineSilhouette.Quad(x1, y1 - t, x2, y1 + INSET, z1, z2));
                }
                if (left) {
                    quads.add(new OutlineSilhouette.Quad(x1 - t, y1, x1 + INSET, y2, z1, z2));
                }
                if (right) {
                    quads.add(new OutlineSilhouette.Quad(x2 - INSET, y1, x2 + t, y2, z1, z2));
                }
                if (up && right) {
                    quads.add(new OutlineSilhouette.Quad(x2 - INSET, y2 - INSET, x2 + t, y2 + t, z1, z2));
                }
                if (up && left) {
                    quads.add(new OutlineSilhouette.Quad(x1 - t, y2 - INSET, x1 + INSET, y2 + t, z1, z2));
                }
                if (down && right) {
                    quads.add(new OutlineSilhouette.Quad(x2 - INSET, y1 - t, x2 + t, y1 + INSET, z1, z2));
                }
                if (down && left) {
                    quads.add(new OutlineSilhouette.Quad(x1 - t, y1 - t, x1 + INSET, y1 + INSET, z1, z2));
                }
            }
        }
        return quads;
    }
}
