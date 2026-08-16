package com.mouba.custom_glow_enchantment_outline.client;

import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The 3D path: outline geometry for items whose model is real geometry rather than vanilla's flat
 * "generated" paper doll -- 3D resource packs (Alternate 3D Tools, custom swords), CIT overrides,
 * anything shipping its own {@code elements}. Tracing such an item's TEXTURE, as
 * {@link OutlineSilhouette} does, would plaster a flat silhouette across a volume.
 * <p>
 * <b>One shell per face of each cuboid.</b> Every baked quad gets a slab grown around it: widened
 * by the outline thickness along the face's OWN in-plane axes, and extended by the same thickness
 * either side of the face along its normal. Two properties make this work:
 * <ul>
 *   <li>the shell is built in the face's own frame, so a cuboid rotated by 22.5 or 45 degrees --
 *       routine in 3D packs -- is hugged exactly, not boxed in an axis-aligned approximation;</li>
 *   <li>shells of faces meeting at an edge overlap, so the rim has no notch at the corners.</li>
 * </ul>
 * Everything the shells cover INSIDE the item is invisible: the item repaints over the outline
 * (see {@link OutlineRenderer#hullRenderType()}), so only what sticks out past the silhouette
 * survives -- from any viewing angle, with no projection plane to choose.
 * <p>
 * An earlier attempt flattened the model onto a single plane and traced that silhouette (the way
 * the trident and shield do). It was rejected on sight: it does not respect the item's cubes.
 */
public final class ModelOutline {

    /** Vanilla's generated item model lives in this Z slab (model space). */
    private static final float SLAB_MIN_Z = 7.5F;
    private static final float SLAB_MAX_Z = 8.5F;
    /** Baked float coordinates never land exactly on the slab bounds. */
    private static final float SLAB_EPSILON = 1.0E-3F;

    /** Below this, a baked quad has no usable plane (degenerate edge) and is skipped. */
    private static final float DEGENERATE = 1.0E-5F;

    /** A face thinner than this (model pixels) is a sliver nobody can see, and rimming it puts an
     *  outline around nothing. 3D packs are full of them: Tactical3D alone has 1892 such faces --
     *  the four edges of plates only 0.05 thick, like its mushroom axe's 11.05 x 9.05 x 0.05 cube.
     *  The plate's two BIG faces still get their outline, so the part keeps its rim; only the
     *  hairline edges are dropped. Measured harmless on 3D Tools and Alternate 3D Tools, whose
     *  thinnest faces sit at 0.10 and above. */
    private static final float MIN_FACE_SIZE = 0.10F;

    /** Same inward bite as the 2D path: keeps a traced bar's inner wall off the item's own edge
     *  wall, which would otherwise z-fight. */
    private static final float INSET = 0.02F;

    /** Budget for the WHOLE model before per-pixel tracing is abandoned. Deliberately not a
     *  per-face budget: a per-face cap of 64 bars silently broke exactly the items that need
     *  tracing most -- Tactical3D's bow draws its whole shape in alpha on ONE 16x24 plate and
     *  needs 76 bars, its netherite axe 72, so both fell back to a rectangle around nothing while
     *  the sword (22 bars) worked. What actually costs frames is the model's total, and traced
     *  bow and axe land at 190 and 162 hulls, which is nothing. Foliage is the case worth
     *  catching: a leaf model traces into 2880. */
    private static final int MAX_MODEL_HULLS = 1200;

    /** Cap on the alpha samples taken along one axis of a face. A pack with an extreme UV span
     *  would otherwise make a single face cost as much as a whole texture. */
    private static final int MAX_FACE_SAMPLES = 64;

    /** Vertex stride of {@code DefaultVertexFormat.BLOCK}, in ints; position is ints 0..2. */
    private static final int VERTEX_STRIDE = 8;

    private record CacheKey(BakedModel model, float thickness) {
    }

    /** Both caches are mandatory rather than optional: without them every frame would re-extract
     *  the model's quads and rebuild every shell. Dropped on resource reload. */
    private static final Map<CacheKey, List<Hull>> CACHE = new ConcurrentHashMap<>();
    private static final Map<BakedModel, Boolean> FLAT_CACHE = new ConcurrentHashMap<>();

    private ModelOutline() {
    }

    public static void clearCache() {
        CACHE.clear();
        FLAT_CACHE.clear();
    }

    /** A model is "flat" when its whole depth fits inside vanilla's paper-doll slab. */
    public static boolean isFlatSlab(float minZ, float maxZ) {
        return minZ >= SLAB_MIN_Z - SLAB_EPSILON && maxZ <= SLAB_MAX_Z + SLAB_EPSILON;
    }

    /** True when this model is vanilla's flat paper doll and must keep the texture-tracing path. */
    public static boolean isFlat(BakedModel model) {
        return FLAT_CACHE.computeIfAbsent(model, m -> {
            List<Face> faces = faces(m);
            if (faces.isEmpty()) {
                return true; // nothing to trace: let the 2D path handle (and skip) it
            }
            float minZ = Float.MAX_VALUE;
            float maxZ = -Float.MAX_VALUE;
            for (Face face : faces) {
                for (int v = 0; v < 4; v++) {
                    float z = face.positions()[v * 3 + 2];
                    minZ = Math.min(minZ, z);
                    maxZ = Math.max(maxZ, z);
                }
            }
            return isFlatSlab(minZ, maxZ);
        });
    }

    public static List<Hull> build(BakedModel model, float thickness) {
        return CACHE.computeIfAbsent(new CacheKey(model, thickness),
                key -> compute(key.model(), key.thickness()));
    }

    private static List<Hull> compute(BakedModel model, float thickness) {
        List<Face> faces = faces(model);
        List<Hull> hulls = new ArrayList<>(faces.size());
        for (Face face : faces) {
            addFace(hulls, face, thickness, true);
        }
        if (hulls.size() <= MAX_MODEL_HULLS) {
            return hulls;
        }
        // Pathological texture (foliage and the like): give up on per-pixel tracing for this model
        // and rim whole faces instead. Fully transparent faces are still dropped, which is the
        // part that matters most.
        hulls = new ArrayList<>(faces.size());
        for (Face face : faces) {
            addFace(hulls, face, thickness, false);
        }
        return hulls;
    }

    /**
     * A face is outlined around its VISIBLE pixels, not around its rectangle. 3D packs routinely
     * include flat plates whose texture is partly (or entirely) transparent -- 9 such elements in
     * Alternate 3D Tools, 685 in the Excalibur pack -- and rimming their full rectangle would draw
     * an outline around nothing.
     * <p>
     * So each face gets the same treatment a flat item gets, only in the face's own plane: sample
     * the texture's alpha over the face, trace the boundary of the opaque cells with the shared
     * {@link OutlineTracer}, and turn each traced bar into a prism straddling the face. The two
     * common cases stay cheap: a fully opaque face takes the single-shell fast path, a fully
     * transparent one contributes nothing at all.
     */
    private static void addFace(List<Hull> hulls, Face face, float thickness, boolean traceAlpha) {
        Frame frame = frameOf(face.positions());
        if (frame == null) {
            return; // degenerate face: no plane to build on
        }
        if (isSliver(frame.lengthU(), frame.lengthV())) {
            return; // invisible hairline edge -- see MIN_FACE_SIZE
        }
        Alpha alpha = sampleAlpha(face, frame);
        if (alpha == null || alpha.allOpaque()) {
            float[] corners = shellCorners(face.positions(), thickness);
            if (corners != null) {
                hulls.add(new Hull(corners));
            }
            return;
        }
        if (alpha.allTransparent()) {
            return; // nothing visible here -- exactly the case this method exists for
        }
        if (!traceAlpha) {
            float[] corners = shellCorners(face.positions(), thickness);
            if (corners != null) {
                hulls.add(new Hull(corners));
            }
            return;
        }
        List<OutlineSilhouette.Quad> bars = OutlineTracer.trace(
                alpha.cols(), alpha.rows(), alpha::solid,
                0.0F, 0.0F, frame.lengthU() / alpha.cols(), frame.lengthV() / alpha.rows(),
                thickness, INSET, -thickness, thickness);
        for (OutlineSilhouette.Quad bar : bars) {
            hulls.add(new Hull(prismCorners(frame, bar)));
        }
    }

    /** Turns a bar traced in the face's own 2D frame into a prism straddling the face's plane. */
    private static float[] prismCorners(Frame frame, OutlineSilhouette.Quad bar) {
        float[] xs = {bar.x1(), bar.x2(), bar.x2(), bar.x1()};
        float[] ys = {bar.y1(), bar.y1(), bar.y2(), bar.y2()};
        float[] corners = new float[Hull.CORNER_COUNT * 3];
        for (int i = 0; i < 4; i++) {
            for (int axis = 0; axis < 3; axis++) {
                float onPlane = frame.origin()[axis] + frame.u()[axis] * xs[i] + frame.v()[axis] * ys[i];
                corners[i * 3 + axis] = onPlane + frame.n()[axis] * bar.z1();
                corners[(i + 4) * 3 + axis] = onPlane + frame.n()[axis] * bar.z2();
            }
        }
        return corners;
    }

    /**
     * Grows one baked face into the 8 corners of its shell. Visible for testing.
     * <p>
     * The face's own frame is rebuilt from its edges: {@code u} along the first edge, {@code v}
     * orthogonalised against it, {@code n} their cross product. Each corner then moves outward by
     * {@code thickness} along both in-plane axes -- away from the centroid, so the face grows on
     * every side rather than being scaled -- and the result is offset by {@code thickness} either
     * side along the normal.
     * <p>
     * Both normal directions are used on purpose: which way a baked quad faces depends on its
     * winding, and the half that ends up inside the item is invisible anyway. It removes any need
     * to guess the outward direction, which no heuristic gets right on concave assemblies.
     *
     * @return 24 floats (8 corners), or {@code null} when the face is degenerate
     */
    static float[] shellCorners(float[] face, float thickness) {
        float[] u = sub(face, 1, face, 0);
        float[] v = sub(face, 3, face, 0);
        float[] n = cross(u, v);
        if (length(u) < DEGENERATE || length(v) < DEGENERATE || length(n) < DEGENERATE) {
            return null;
        }
        normalize(n);
        normalize(u);
        // Orthogonalise v against u so the two in-plane axes are independent: a sheared quad would
        // otherwise grow lopsided.
        float dot = u[0] * v[0] + u[1] * v[1] + u[2] * v[2];
        v[0] -= u[0] * dot;
        v[1] -= u[1] * dot;
        v[2] -= u[2] * dot;
        if (length(v) < DEGENERATE) {
            return null;
        }
        normalize(v);

        float cx = (face[0] + face[3] + face[6] + face[9]) / 4.0F;
        float cy = (face[1] + face[4] + face[7] + face[10]) / 4.0F;
        float cz = (face[2] + face[5] + face[8] + face[11]) / 4.0F;

        float[] corners = new float[Hull.CORNER_COUNT * 3];
        for (int i = 0; i < 4; i++) {
            float px = face[i * 3];
            float py = face[i * 3 + 1];
            float pz = face[i * 3 + 2];
            float ox = px - cx;
            float oy = py - cy;
            float oz = pz - cz;
            float su = (ox * u[0] + oy * u[1] + oz * u[2]) >= 0 ? thickness : -thickness;
            float sv = (ox * v[0] + oy * v[1] + oz * v[2]) >= 0 ? thickness : -thickness;
            float ex = px + u[0] * su + v[0] * sv;
            float ey = py + u[1] * su + v[1] * sv;
            float ez = pz + u[2] * su + v[2] * sv;
            // corners 0..3 = one side of the face, 4..7 = the other, same rotational order
            corners[i * 3] = ex - n[0] * thickness;
            corners[i * 3 + 1] = ey - n[1] * thickness;
            corners[i * 3 + 2] = ez - n[2] * thickness;
            corners[(i + 4) * 3] = ex + n[0] * thickness;
            corners[(i + 4) * 3 + 1] = ey + n[1] * thickness;
            corners[(i + 4) * 3 + 2] = ez + n[2] * thickness;
        }
        return corners;
    }

    /** One baked quad: 4 positions in model space, the 4 matching atlas UVs, and its sprite. */
    private record Face(float[] positions, float[] uvs, TextureAtlasSprite sprite) {
    }

    /** The face's own orthonormal frame plus its real extents, so a bar traced in 2D can be put
     *  back in model space. */
    private record Frame(float[] origin, float[] u, float[] v, float[] n, float lengthU, float lengthV) {
    }

    /** The face's alpha mask, sampled on a {@code cols x rows} grid, row 0 along {@code +v}. */
    private record Alpha(int cols, int rows, boolean[] mask, int opaqueCount) {
        boolean solid(int col, int row) {
            return mask[row * cols + col];
        }

        boolean allOpaque() {
            return opaqueCount == mask.length;
        }

        boolean allTransparent() {
            return opaqueCount == 0;
        }
    }

    /** Every quad of the model, in model space -- baked vertices are block space, hence the x16. */
    private static List<Face> faces(BakedModel model) {
        RandomSource random = RandomSource.create();
        List<BakedQuad> baked = new ArrayList<>(model.getQuads(null, null, random));
        for (Direction direction : Direction.values()) {
            baked.addAll(model.getQuads(null, direction, random));
        }
        List<Face> out = new ArrayList<>(baked.size());
        for (BakedQuad quad : baked) {
            int[] vertices = quad.getVertices();
            if (vertices.length < 4 * VERTEX_STRIDE) {
                continue;
            }
            float[] positions = new float[12];
            float[] uvs = new float[8];
            for (int v = 0; v < 4; v++) {
                int base = v * VERTEX_STRIDE;
                positions[v * 3] = Float.intBitsToFloat(vertices[base]) * 16.0F;
                positions[v * 3 + 1] = Float.intBitsToFloat(vertices[base + 1]) * 16.0F;
                positions[v * 3 + 2] = Float.intBitsToFloat(vertices[base + 2]) * 16.0F;
                // ints 4 and 5 of each vertex are the atlas UV (DefaultVertexFormat.BLOCK)
                uvs[v * 2] = Float.intBitsToFloat(vertices[base + 4]);
                uvs[v * 2 + 1] = Float.intBitsToFloat(vertices[base + 5]);
            }
            out.add(new Face(positions, uvs, quad.getSprite()));
        }
        return out;
    }

    /** The face's plane, or {@code null} when it is degenerate. */
    private static Frame frameOf(float[] face) {
        float[] u = sub(face, 1, face, 0);
        float[] v = sub(face, 3, face, 0);
        float[] n = cross(u, v);
        float lengthU = length(u);
        if (lengthU < DEGENERATE || length(v) < DEGENERATE || length(n) < DEGENERATE) {
            return null;
        }
        normalize(n);
        normalize(u);
        float dot = u[0] * v[0] + u[1] * v[1] + u[2] * v[2];
        v[0] -= u[0] * dot;
        v[1] -= u[1] * dot;
        v[2] -= u[2] * dot;
        float lengthV = length(v);
        if (lengthV < DEGENERATE) {
            return null;
        }
        normalize(v);
        return new Frame(new float[]{face[0], face[1], face[2]}, u, v, n, lengthU, lengthV);
    }

    /**
     * Samples the face's texture alpha on a grid of texels. Cell centres are inverse-mapped to UV
     * by bilinear interpolation of the four corner UVs, which follows any rotation or flip the
     * model applied to them -- no assumption about how the pack laid its texture out.
     *
     * @return {@code null} when the face has no usable sprite or UV span, in which case the caller
     *         falls back to rimming the whole rectangle
     */
    private static Alpha sampleAlpha(Face face, Frame frame) {
        TextureAtlasSprite sprite = face.sprite();
        if (sprite == null) {
            return null;
        }
        SpriteContents contents = sprite.contents();
        float spanU = sprite.getU1() - sprite.getU0();
        float spanV = sprite.getV1() - sprite.getV0();
        if (contents == null || Math.abs(spanU) < 1.0E-9F || Math.abs(spanV) < 1.0E-9F) {
            return null;
        }
        int width = contents.width();
        int height = contents.height();
        // Texels covered along each of the face's own axes. Measured as a real 2D distance in
        // texel space, NOT as the difference of the U components: when a pack rotates a face's UV
        // by 90 degrees (168 such faces in the 3D Tools pack alone, 47 in Tactical3D), U stops
        // varying along the first edge entirely, and reading only the U difference collapsed the
        // grid to a single sample -- one pixel then decided the whole face, so a face with a
        // transparent middle was rimmed as a full rectangle.
        int cols = Math.min(texelsBetween(face.uvs(), 0, 1, spanU, spanV, width, height), MAX_FACE_SAMPLES);
        int rows = Math.min(texelsBetween(face.uvs(), 0, 3, spanU, spanV, width, height), MAX_FACE_SAMPLES);
        int frameIndex = contents.getUniqueFrames().findFirst().orElse(0);

        boolean[] mask = new boolean[cols * rows];
        int opaque = 0;
        for (int row = 0; row < rows; row++) {
            float t = (row + 0.5F) / rows;
            for (int col = 0; col < cols; col++) {
                float s = (col + 0.5F) / cols;
                float u = bilerp(face.uvs()[0], face.uvs()[2], face.uvs()[4], face.uvs()[6], s, t);
                float v = bilerp(face.uvs()[1], face.uvs()[3], face.uvs()[5], face.uvs()[7], s, t);
                int x = Mth.clamp((int) ((u - sprite.getU0()) / spanU * width), 0, width - 1);
                int y = Mth.clamp((int) ((v - sprite.getV0()) / spanV * height), 0, height - 1);
                if (!contents.isTransparent(frameIndex, x, y)) {
                    mask[row * cols + col] = true;
                    opaque++;
                }
            }
        }
        return new Alpha(cols, rows, mask, opaque);
    }

    /** Visible for testing: is this face too thin to be worth outlining? */
    static boolean isSliver(float lengthU, float lengthV) {
        return Math.min(lengthU, lengthV) < MIN_FACE_SIZE;
    }

    /** How many texels separate two of the face's UV corners, as a 2D distance in the sprite's
     *  texel space. Rounded UP so a face is never sampled more coarsely than its texture, and
     *  never below 1. */
    private static int texelsBetween(
            float[] uvs, int from, int to, float spanU, float spanV, int width, int height) {
        float du = (uvs[to * 2] - uvs[from * 2]) / spanU * width;
        float dv = (uvs[to * 2 + 1] - uvs[from * 2 + 1]) / spanV * height;
        return texelCount((float) Math.sqrt(du * du + dv * dv));
    }

    /** Visible for testing: texel distance to grid size. */
    static int texelCount(float distance) {
        // The epsilon keeps an exact 8.0 span at 8 cells instead of 9 through float noise.
        return Math.max(1, (int) Math.ceil(distance - 1.0E-3F));
    }

    /** Bilinear blend over the quad's four corners, in the order they are wound. */
    private static float bilerp(float c0, float c1, float c2, float c3, float s, float t) {
        return (1 - s) * (1 - t) * c0 + s * (1 - t) * c1 + s * t * c2 + (1 - s) * t * c3;
    }

    private static float[] sub(float[] a, int ai, float[] b, int bi) {
        return new float[]{a[ai * 3] - b[bi * 3], a[ai * 3 + 1] - b[bi * 3 + 1], a[ai * 3 + 2] - b[bi * 3 + 2]};
    }

    private static float[] cross(float[] a, float[] b) {
        return new float[]{
                a[1] * b[2] - a[2] * b[1],
                a[2] * b[0] - a[0] * b[2],
                a[0] * b[1] - a[1] * b[0]};
    }

    private static float length(float[] a) {
        return (float) Math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]);
    }

    private static void normalize(float[] a) {
        float len = length(a);
        a[0] /= len;
        a[1] /= len;
        a[2] /= len;
    }
}
