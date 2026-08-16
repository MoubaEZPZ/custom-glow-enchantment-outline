package com.mouba.custom_glow_enchantment_outline.client;

import java.util.ArrayList;
import java.util.List;

/**
 * Outline geometry for the shield's in-hand 3D model -- like the trident, the shield bypasses
 * the paper-doll pipeline ({@code BlockEntityWithoutLevelRenderer} renders a dedicated
 * {@code ShieldModel}). From {@code ShieldModel.createLayer} (model-pixel units, Y up):
 * <ul>
 *   <li>plate: (-6, -11, -2) to (6, 11, -1) -- the 12x22x1 face everyone sees</li>
 *   <li>handle: (-1, -3, -1) to (1, 3, 5) -- BEHIND the plate, gripped by the hand</li>
 * </ul>
 * Only the plate is outlined: the handle sits behind it, buried in the holder's fist, and an
 * outline around it would just poke through the arm. A plain rectangle needs no occupancy grid:
 * 4 bars + 4 corner blocks around the plate, Z wrapping the plate's own depth by the thickness
 * (same Z-wrap convention as {@link TridentOutline}). Quads are emitted in the model's own pixel
 * space; the caller replicates the shield's render transforms (the same Y/Z flip + /16
 * model-pixel scale the trident path uses -- {@code BlockEntityWithoutLevelRenderer} applies
 * {@code scale(1,-1,-1)} to both).
 */
public final class ShieldOutline {

    private static final float INSET = 0.02F;

    private static final float PLATE_X1 = -6.0F;
    private static final float PLATE_Y1 = -11.0F;
    private static final float PLATE_X2 = 6.0F;
    private static final float PLATE_Y2 = 11.0F;
    private static final float MODEL_MIN_Z = -2.0F;
    private static final float MODEL_MAX_Z = -1.0F;

    private static final java.util.Map<Float, List<OutlineSilhouette.Quad>> CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();

    private ShieldOutline() {
    }

    public static List<OutlineSilhouette.Quad> build(float t) {
        return CACHE.computeIfAbsent(t, ShieldOutline::compute);
    }

    private static List<OutlineSilhouette.Quad> compute(float t) {
        List<OutlineSilhouette.Quad> quads = new ArrayList<>(8);
        float z1 = MODEL_MIN_Z - t;
        float z2 = MODEL_MAX_Z + t;
        // Bars (top/bottom/left/right), biting INSET into the plate so the inner wall is never
        // coplanar with the plate's own edge wall.
        quads.add(new OutlineSilhouette.Quad(PLATE_X1, PLATE_Y2 - INSET, PLATE_X2, PLATE_Y2 + t, z1, z2)); // top
        quads.add(new OutlineSilhouette.Quad(PLATE_X1, PLATE_Y1 - t, PLATE_X2, PLATE_Y1 + INSET, z1, z2)); // bottom
        quads.add(new OutlineSilhouette.Quad(PLATE_X1 - t, PLATE_Y1, PLATE_X1 + INSET, PLATE_Y2, z1, z2)); // left
        quads.add(new OutlineSilhouette.Quad(PLATE_X2 - INSET, PLATE_Y1, PLATE_X2 + t, PLATE_Y2, z1, z2)); // right
        // Corners.
        quads.add(new OutlineSilhouette.Quad(PLATE_X1 - t, PLATE_Y2 - INSET, PLATE_X1 + INSET, PLATE_Y2 + t, z1, z2));
        quads.add(new OutlineSilhouette.Quad(PLATE_X2 - INSET, PLATE_Y2 - INSET, PLATE_X2 + t, PLATE_Y2 + t, z1, z2));
        quads.add(new OutlineSilhouette.Quad(PLATE_X1 - t, PLATE_Y1 - t, PLATE_X1 + INSET, PLATE_Y1 + INSET, z1, z2));
        quads.add(new OutlineSilhouette.Quad(PLATE_X2 - INSET, PLATE_Y1 - t, PLATE_X2 + t, PLATE_Y1 + INSET, z1, z2));
        return quads;
    }
}
