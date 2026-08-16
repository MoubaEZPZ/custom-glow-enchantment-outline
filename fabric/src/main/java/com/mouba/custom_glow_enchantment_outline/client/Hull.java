package com.mouba.custom_glow_enchantment_outline.client;

/**
 * One convex six-faced solid of the outline, given by its 8 corners -- the single geometry type
 * every producer hands to {@link OutlineRenderer} and {@link OutlineLatePass}.
 * <p>
 * It replaced a plain axis-aligned box when the 3D path started hugging the item's own cuboids:
 * a face of a cuboid rotated by 22.5 or 45 degrees (routine in 3D resource packs) simply cannot be
 * expressed as an axis-aligned box. The flat, trident and shield paths still author axis-aligned
 * rims and reach this type through {@link #ofBox}.
 * <p>
 * Corner order: {@code 0..3} walk one face, {@code 4..7} walk the opposite face in the SAME
 * rotational order, so corner {@code i} and corner {@code i + 4} are joined by an edge. Winding is
 * irrelevant -- the outline render type is {@code NO_CULL}.
 */
public record Hull(float[] corners) {

    public static final int CORNER_COUNT = 8;

    public Hull {
        if (corners.length != CORNER_COUNT * 3) {
            throw new IllegalArgumentException("a hull needs 8 corners, got " + corners.length / 3);
        }
    }

    /** Axis-aligned box, the shape the 2D, trident and shield paths emit. */
    public static Hull ofBox(float x1, float y1, float z1, float x2, float y2, float z2) {
        return new Hull(new float[]{
                x1, y1, z1, x2, y1, z1, x2, y2, z1, x1, y2, z1, // near face
                x1, y1, z2, x2, y1, z2, x2, y2, z2, x1, y2, z2, // far face, same order
        });
    }

    public static Hull ofBox(OutlineSilhouette.Quad quad) {
        return ofBox(quad.x1(), quad.y1(), quad.z1(), quad.x2(), quad.y2(), quad.z2());
    }

    public float x(int corner) {
        return corners[corner * 3];
    }

    public float y(int corner) {
        return corners[corner * 3 + 1];
    }

    public float z(int corner) {
        return corners[corner * 3 + 2];
    }

    /** Axis-aligned bounds of the eight corners. Used where a renderer needs a flat rectangle
     *  rather than the solid -- for a hull that IS an axis-aligned box these give back exactly the
     *  box it was built from. */
    public float minX() {
        return bound(0, true);
    }

    public float maxX() {
        return bound(0, false);
    }

    public float minY() {
        return bound(1, true);
    }

    public float maxY() {
        return bound(1, false);
    }

    public float minZ() {
        return bound(2, true);
    }

    public float maxZ() {
        return bound(2, false);
    }

    private float bound(int axis, boolean min) {
        float result = corners[axis];
        for (int corner = 1; corner < CORNER_COUNT; corner++) {
            float value = corners[corner * 3 + axis];
            result = min ? Math.min(result, value) : Math.max(result, value);
        }
        return result;
    }

    /** The six faces as corner indices: the two opposite faces, then the four sides. */
    public static final int[][] FACES = {
            {0, 1, 2, 3},
            {4, 5, 6, 7},
            {0, 1, 5, 4},
            {1, 2, 6, 5},
            {2, 3, 7, 6},
            {3, 0, 4, 7},
    };
}
