package com.mouba.custom_glow_enchantment_outline.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.fabricmc.fabric.api.client.rendering.v1.BuiltinItemRendererRegistry;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Outline geometry for items drawn by a mod's own {@link BlockEntityWithoutLevelRenderer} instead
 * of by the model system -- Create's cardboard sword is the case that exposed the gap.
 * <p>
 * Such an item's {@code BakedModel} is only a wrapper: it answers {@code isCustomRenderer() = true}
 * and its {@code getQuads} still returns the FLAT inventory model, while the real 3D geometry lives
 * inside the renderer and never passes through the model system (Create's {@code applyTransform}
 * even returns the wrapper itself). Tracing that model therefore outlined the inventory icon while
 * the hand showed something else entirely.
 * <p>
 * So the geometry is taken from the only place that has it: the renderer is invoked ONCE, on a
 * throwaway buffer that draws nothing and merely records the vertices it is handed. That costs one
 * silent render the first time an item is seen, is cached from then on, and needs no interception
 * of vanilla's own call -- which keeps it clear of Iris, Sodium and any other mod hooking the
 * render path. It also works for any mod's renderer without knowing anything about it.
 */
public final class CustomRendererGeometry {

    /** Captured vertices are in block units (the renderer bakes its own /16), while the outline
     *  thickness is authored in model pixels. */
    private static final float PIXELS_PER_BLOCK = 16.0F;

    /** Same sliver rule as {@link ModelOutline}, expressed in block units. */
    private static final float MIN_FACE_SIZE = 0.10F / PIXELS_PER_BLOCK;

    private record CacheKey(Item item, float thickness) {
    }

    private static final Map<Item, List<float[]>> FACES = new ConcurrentHashMap<>();
    private static final Map<CacheKey, List<Hull>> HULLS = new ConcurrentHashMap<>();
    /** Renderers that threw or drew nothing: never asked twice. */
    private static final Map<Item, Boolean> FAILED = new ConcurrentHashMap<>();

    private CustomRendererGeometry() {
    }

    public static void clearCache() {
        FACES.clear();
        HULLS.clear();
        FAILED.clear();
    }

    /** {@code null} when this item has no usable custom geometry. */
    public static List<Hull> hulls(ItemStack stack, ItemDisplayContext context, float thicknessPixels) {
        Item item = stack.getItem();
        if (FAILED.containsKey(item)) {
            return null;
        }
        List<float[]> faces = FACES.computeIfAbsent(item, key -> capture(stack, context));
        if (faces.isEmpty()) {
            FAILED.put(item, Boolean.TRUE);
            return null;
        }
        return HULLS.computeIfAbsent(new CacheKey(item, thicknessPixels),
                key -> build(faces, key.thickness() / PIXELS_PER_BLOCK));
    }

    private static List<Hull> build(List<float[]> faces, float thickness) {
        List<Hull> hulls = new ArrayList<>(faces.size());
        for (float[] face : faces) {
            if (isSliver(face)) {
                continue;
            }
            float[] corners = ModelOutline.shellCorners(face, thickness);
            if (corners != null) {
                hulls.add(new Hull(corners));
            }
        }
        return hulls;
    }

    /** Edge-on hairlines produce a rim around nothing, exactly as in the model path. */
    private static boolean isSliver(float[] face) {
        float edgeA = distance(face, 0, 1);
        float edgeB = distance(face, 0, 3);
        return Math.min(edgeA, edgeB) < MIN_FACE_SIZE;
    }

    private static float distance(float[] face, int a, int b) {
        float dx = face[b * 3] - face[a * 3];
        float dy = face[b * 3 + 1] - face[a * 3 + 1];
        float dz = face[b * 3 + 2] - face[a * 3 + 2];
        return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** Runs the item's own renderer against a recording buffer, on an identity pose, so the
     *  captured coordinates land in exactly the space the real call will be given. */
    private static List<float[]> capture(ItemStack stack, ItemDisplayContext context) {
        Recorder recorder = new Recorder();
        try {
            // Fabric routes custom item rendering through its own registry rather than through
            // the vanilla BlockEntityWithoutLevelRenderer, so the renderer is looked up there.
            BuiltinItemRendererRegistry.DynamicItemRenderer renderer =
                    BuiltinItemRendererRegistry.INSTANCE.get(stack.getItem());
            if (renderer == null) {
                return List.of();
            }
            renderer.render(stack.copy(), context, new PoseStack(), recorder,
                    LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
        } catch (Exception | LinkageError e) {
            // Another mod's renderer, called outside its usual context: if it dislikes that, the
            // item simply gets no outline rather than crashing the game.
            return List.of();
        }
        return recorder.faces;
    }

    /** Records positions and throws everything else away; nothing reaches the screen. */
    private static final class Recorder implements MultiBufferSource {

        private final List<float[]> faces = new ArrayList<>();

        @Override
        public VertexConsumer getBuffer(RenderType renderType) {
            // Only quads are grouped into faces, and the glint passes would just duplicate the
            // whole model.
            boolean usable = renderType.mode() == VertexFormat.Mode.QUADS
                    && !renderType.toString().contains("glint");
            return usable ? new QuadRecorder(faces) : NO_OP;
        }
    }

    private static final VertexConsumer NO_OP = new QuadRecorder(null);

    /** 1.20.1's VertexConsumer is the older builder style: coordinates arrive through
     *  {@code vertex(...)} and a vertex is only complete at {@code endVertex()}. */
    private static final class QuadRecorder implements VertexConsumer {

        private final List<float[]> faces;
        private final float[] pending = new float[12];
        private int vertex;
        private float x;
        private float y;
        private float z;

        QuadRecorder(List<float[]> faces) {
            this.faces = faces;
        }

        @Override
        public VertexConsumer vertex(double vx, double vy, double vz) {
            this.x = (float) vx;
            this.y = (float) vy;
            this.z = (float) vz;
            return this;
        }

        @Override
        public void endVertex() {
            if (faces == null) {
                return;
            }
            pending[vertex * 3] = x;
            pending[vertex * 3 + 1] = y;
            pending[vertex * 3 + 2] = z;
            if (++vertex == 4) {
                faces.add(pending.clone());
                vertex = 0;
            }
        }

        @Override
        public VertexConsumer color(int red, int green, int blue, int alpha) {
            return this;
        }

        @Override
        public VertexConsumer uv(float u, float v) {
            return this;
        }

        @Override
        public VertexConsumer overlayCoords(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer uv2(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer normal(float nx, float ny, float nz) {
            return this;
        }

        @Override
        public void defaultColor(int red, int green, int blue, int alpha) {
        }

        @Override
        public void unsetDefaultColor() {
        }
    }
}
