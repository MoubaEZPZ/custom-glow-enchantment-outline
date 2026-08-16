package com.mouba.custom_glow_enchantment_outline.client;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SequencedMap;

/**
 * Captures the outline (and, for the item-in-front redraw, the item's own geometry) and REPLAYS it
 * immediately at a controlled point, drawing the mod's custom hull directly (Tesselator +
 * {@code RenderType.draw}) rather than through the submit-node collector (which flushes at a point
 * we don't control).
 * <p>
 * Two capture buckets, replayed at two points depending on view + shader state -- always chosen so
 * the draw lands where its result survives:
 * <ul>
 *   <li><b>World / third person</b> ({@code PENDING}): Vanilla -> {@link #onAfterWeather}.
 *       Shader -> the HEAD of the translucent terrain group render, before water (Iris phase
 *       {@code TERRAIN_TRANSLUCENT} is already active there, so the custom hull actually renders;
 *       a NeoForge stage event would be at Iris phase NONE = invisible).
 *   <li><b>Hand / first person</b> ({@code HAND_PENDING}, shader only): replayed at the RETURN of
 *       {@code renderHandsWithItems}, still inside Iris' {@code HAND_SOLID} phase. Vanilla first
 *       person submits inline instead (it renders after the world with a clean depth buffer).
 * </ul>
 * The replay reproduces first person's DRAW ORDER: (1) outline color (hull); (2) the item's own
 * quads redrawn over it so the item stays in front; (3) trident/shield models redrawn (special
 * renderer); (4) shader-only full-volume depth stamp, so later translucent composites respect it.
 */
public final class OutlineDeferred {

    private record Entry(PoseStack.Pose outlinePose, List<Hull> outlineQuads,
            ItemStack stack, @Nullable PoseStack.Pose itemPose, @Nullable List<BakedQuad> itemQuads,
            @Nullable int[] tintLayers, int light, int overlay,
            @Nullable ItemStackRenderState.FoilType foilType) {
    }

    /** Renders a special model (trident/shield) into {@code buffer} at {@code poseStack}. */
    public interface SpecialItemRenderer {
        void render(PoseStack poseStack, VertexConsumer buffer);
    }

    private record SpecialEntry(PoseStack.Pose pose, RenderType renderType, SpecialItemRenderer renderer) {
    }

    private static final List<Entry> PENDING = new ArrayList<>();
    private static final List<SpecialEntry> SPECIAL_PENDING = new ArrayList<>();
    private static final List<Entry> HAND_PENDING = new ArrayList<>();
    private static final List<SpecialEntry> HAND_SPECIAL_PENDING = new ArrayList<>();

    private OutlineDeferred() {
    }

    // ---- capture (world / third person) --------------------------------------------------------

    /** Paper-doll: outline + the item's baked quads (for the over-draw that keeps the item in front).
     *  {@code poseStack} carries the item's model-space pose (what submitItem got). */
    public static void capture(PoseStack poseStack, ItemStack stack,
            List<Hull> outlineQuads, List<BakedQuad> itemQuads,
            int[] tintLayers, int light, int overlay, ItemStackRenderState.FoilType foilType) {
        PENDING.add(paperDoll(poseStack, stack, outlineQuads, itemQuads, tintLayers, light, overlay, foilType));
    }

    /** Trident/shield outline (no baked quads). {@code poseStack} already carries the flip. */
    public static void captureOutlineOnly(PoseStack poseStack, ItemStack stack,
            List<Hull> outlineQuads) {
        PENDING.add(outlineOnly(poseStack, stack, outlineQuads));
    }

    /** Trident/shield item model, to over-draw the deferred outline (third person). */
    public static void captureSpecialItem(PoseStack poseStack, RenderType renderType,
            SpecialItemRenderer renderer) {
        SPECIAL_PENDING.add(new SpecialEntry(poseStack.last().copy(), renderType, renderer));
    }

    // ---- capture (hand / first person, shader only) --------------------------------------------

    public static void captureHand(PoseStack poseStack, ItemStack stack,
            List<Hull> outlineQuads, List<BakedQuad> itemQuads,
            int[] tintLayers, int light, int overlay, ItemStackRenderState.FoilType foilType) {
        HAND_PENDING.add(paperDoll(poseStack, stack, outlineQuads, itemQuads, tintLayers, light, overlay, foilType));
    }

    public static void captureHandOutlineOnly(PoseStack poseStack, ItemStack stack,
            List<Hull> outlineQuads) {
        HAND_PENDING.add(outlineOnly(poseStack, stack, outlineQuads));
    }

    public static void captureHandSpecialItem(PoseStack poseStack, RenderType renderType,
            SpecialItemRenderer renderer) {
        HAND_SPECIAL_PENDING.add(new SpecialEntry(poseStack.last().copy(), renderType, renderer));
    }

    private static Entry paperDoll(PoseStack poseStack, ItemStack stack,
            List<Hull> outlineQuads, List<BakedQuad> itemQuads,
            int[] tintLayers, int light, int overlay, ItemStackRenderState.FoilType foilType) {
        PoseStack.Pose itemPose = poseStack.last().copy();
        poseStack.pushPose();
        poseStack.scale(1.0f / 16.0f, 1.0f / 16.0f, 1.0f / 16.0f);
        PoseStack.Pose outlinePose = poseStack.last().copy();
        poseStack.popPose();
        return new Entry(outlinePose, outlineQuads, stack, itemPose, itemQuads,
                tintLayers.clone(), light, overlay, foilType);
    }

    private static Entry outlineOnly(PoseStack poseStack, ItemStack stack,
            List<Hull> outlineQuads) {
        poseStack.pushPose();
        poseStack.scale(1.0f / 16.0f, 1.0f / 16.0f, 1.0f / 16.0f);
        PoseStack.Pose outlinePose = poseStack.last().copy();
        poseStack.popPose();
        return new Entry(outlinePose, outlineQuads, stack, null, null, null, 0, 0, null);
    }

    // ---- replay --------------------------------------------------------------------------------

    /** Vanilla trigger: after water/clouds/weather. Under a shader pack this stage is Iris phase
     *  NONE (custom hull invisible), so the shader path replays from the translucent-terrain HEAD
     *  ({@code ChunkSectionsToRenderMixin}) instead -- skip here. */
    public static void onAfterWeather(net.neoforged.neoforge.client.event.RenderLevelStageEvent.AfterWeather event) {
        if (!IrisCompat.isShaderPackInUse()) {
            drawPending();
        }
    }

    /** World/third-person replay. */
    public static void drawPending() {
        drawList(PENDING, SPECIAL_PENDING, false);
    }

    /** Hand/first-person replay (shader only). */
    public static void drawHandPending() {
        drawList(HAND_PENDING, HAND_SPECIAL_PENDING, true);
    }

    /** One opaque, uniformly emissive POSITION_COLOR volume. LIGHTNING has no face normals, so
     *  shader packs cannot shade its sides independently. */
    private static MeshData buildShaderBoxes(List<Entry> entries, float rgbScale) {
        BufferBuilder b = Tesselator.getInstance()
                .begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (Entry entry : entries) {
            for (Hull q : entry.outlineQuads()) {
                OutlineRenderer.boxShaderColor(b, entry.outlinePose(), entry.stack(), rgbScale, q);
            }
        }
        return b.build();
    }

    /** Full-volume depth stamp, matching the working 1.21.1 replay exactly. It runs after the item
     *  repaint: item pixels already wrote their nearer depth, while every visible face of the rim
     *  gets its true Z value. A flattened mid-plane left a gap between the visible front face and
     *  the stamp where water/cloud/foliage composites could still pass. */
    private static MeshData buildDepthStamp(List<Entry> entries) {
        BufferBuilder b = Tesselator.getInstance()
                .begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (Entry entry : entries) {
            for (Hull q : entry.outlineQuads()) {
                OutlineRenderer.box(b, entry.outlinePose(), entry.stack(), 1.0f, q);
            }
        }
        return b.build();
    }

    /** A fresh BLOCK-format mesh of every entry's opaque base bars (flat frame at the item front). */
    private static MeshData buildBaseFlat(List<Entry> entries) {
        BufferBuilder b = Tesselator.getInstance()
                .begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
        for (Entry entry : entries) {
            for (Hull q : entry.outlineQuads()) {
                OutlineRenderer.boxBaseBlock(b, entry.outlinePose(), entry.stack(), q);
            }
        }
        return b.build();
    }

    private static void drawList(List<Entry> entries, List<SpecialEntry> specials, boolean hand) {
        if (entries.isEmpty() && specials.isEmpty()) {
            return;
        }
        if (IrisCompat.isShaderPackInUse()) {
            // Exact 1.21.1 color pass: one POSITION_COLOR volume, classified as BASIC_COLOR by
            // Iris. There is deliberately no separate halo geometry; Complementary's lighting and
            // bloom come from this opaque volume itself.
            MeshData colorMesh = buildShaderBoxes(entries, 1.0f);
            if (colorMesh != null) {
                HullRenderTypes.shaderColor(hand).draw(colorMesh);
            }
            drawItems(entries, false);
            drawSpecials(specials);
            // Final invisible full-volume Z stamp: prevents foliage, water, weather and shader
            // composites geometrically behind any visible outline face from bleeding through. The
            // item was already repainted, so its nearer stored depth wins without changing color.
            MeshData depthMesh = buildDepthStamp(entries);
            if (depthMesh != null) {
                HullRenderTypes.depth().draw(depthMesh);
            }
            entries.clear();
            specials.clear();
            return;
        }
        // VANILLA: outline (custom hull, LEQUAL, no depth write) then REDRAW the item over it so it
        // stays in front. This runs at renderHandsWithItems RETURN for first person too (see the
        // submit mixin), i.e. AFTER Punchy's arm -- so normal depth testing already resolves the hand
        // correctly (item held IN the hand, fingers occlude it, outline around it), exactly like the
        // shader path. The earlier bug was the outline being submitted INLINE before Punchy's arm; the
        // deferral fixes it without forcing everything in front (which floated the item over the hand).
        BufferBuilder builder = Tesselator.getInstance()
                .begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (Entry entry : entries) {
            for (Hull q : entry.outlineQuads()) {
                OutlineRenderer.box(builder, entry.outlinePose(), entry.stack(), 1.0f, q);
            }
        }
        MeshData outlineMesh = builder.build();
        if (outlineMesh != null) {
            OutlineRenderer.hullRenderType().draw(outlineMesh);
        }
        drawItems(entries, false);
        drawSpecials(specials);
        entries.clear();
        specials.clear();
    }

    /** Redraw each paper-doll item's own quads (FULL_BRIGHT) at its captured pose. When
     *  {@code foreground} (first person), the quads are remapped to ALWAYS-pass foreground render
     *  types so the item wins over Punchy's arm and covers the foreground outline; the glint replay
     *  still uses the original quads (its EQUAL depth test matches the depth the foreground item just
     *  wrote at the same pose). */
    private static void drawItems(List<Entry> entries, boolean foreground) {
        for (Entry entry : entries) {
            if (entry.itemQuads() == null || entry.itemQuads().isEmpty()) {
                continue;
            }
            List<BakedQuad> itemQuads = foreground
                    ? ForegroundRenderTypes.foregroundQuads(entry.itemQuads()) : entry.itemQuads();
            Map<RenderType, List<BakedQuad>> quadsByType = new LinkedHashMap<>();
            for (BakedQuad quad : itemQuads) {
                quadsByType.computeIfAbsent(quad.materialInfo().itemRenderType(), ignored -> new ArrayList<>())
                        .add(quad);
            }
            for (Map.Entry<RenderType, List<BakedQuad>> group : quadsByType.entrySet()) {
                BufferBuilder itemBuilder = Tesselator.getInstance()
                        .begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.ENTITY);
                QuadInstance instance = new QuadInstance();
                instance.setLightCoords(LightCoordsUtil.FULL_BRIGHT);
                instance.setOverlayCoords(entry.overlay());
                for (BakedQuad quad : group.getValue()) {
                    int tintIndex = quad.materialInfo().tintIndex();
                    int[] tints = entry.tintLayers();
                    instance.setColor(tintIndex >= 0 && tints != null && tintIndex < tints.length
                            ? tints[tintIndex] : -1);
                    itemBuilder.putBakedQuad(entry.itemPose(), quad, instance);
                }
                MeshData itemMesh = itemBuilder.build();
                if (itemMesh != null) {
                    group.getKey().draw(itemMesh);
                }
            }
            // Glint replay: the base pass above wrote the item's depth at itemPose, so the glint's
            // CompareOp.EQUAL test matches only if replayed immediately after at the SAME pose. Without
            // this the redrawn item loses its enchantment glint (third person, and first person under a
            // shader, both go through this redraw; first-person vanilla keeps the native glint).
            if (entry.foilType() != null && entry.foilType() != ItemStackRenderState.FoilType.NONE) {
                BufferBuilder glintBuilder = Tesselator.getInstance()
                        .begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
                QuadInstance glintInstance = new QuadInstance();
                glintInstance.setLightCoords(LightCoordsUtil.FULL_BRIGHT);
                glintInstance.setOverlayCoords(entry.overlay());
                glintInstance.setColor(-1);
                for (BakedQuad quad : entry.itemQuads()) {
                    glintBuilder.putBakedQuad(entry.itemPose(), quad, glintInstance);
                }
                MeshData glintMesh = glintBuilder.build();
                if (glintMesh != null) {
                    RenderTypes.glint().draw(glintMesh);
                }
            }
        }
    }

    /** Redraw each trident/shield special model at its captured pose, WITH its enchantment glint --
     *  reproducing vanilla's own model-part foil mechanism instead of improvising one.
     *  <p>
     *  {@code ModelPartFeatureRenderer} (the vanilla consumer of {@code submitModelPart}) never draws
     *  the glint as a second pass: when the submit carries {@code hasFoil}, it renders the model ONCE
     *  into {@code ItemFeatureRenderer.getFoilBuffer(...)}, a {@code VertexMultiConsumer} that fans the
     *  same vertices into the glint render type AND the base one at once (and for the shield, the atlas
     *  sprite wraps that combined consumer -- exactly what our shield capture lambda does with the
     *  buffer it is handed). Drawing a separate glint mesh by hand instead gave the shield
     *  sprite-remapped UVs on the glint texture (glint invisible) and the trident a second,
     *  differently-mapped copy fighting the native one (flicker); it also wasn't recognised as a glint
     *  program by Iris. Verified on 1.21.11 in game, then ported here (26.1.2 moved the helper from
     *  {@code ItemRenderer} to {@code feature.ItemFeatureRenderer}; same signature).
     *  <p>
     *  The buffer source keeps FIXED buffers for the glint types: {@code VertexMultiConsumer.create}
     *  throws "Duplicate delegates" if the glint and the base type resolve to the same shared builder. */
    private static void drawSpecials(List<SpecialEntry> specials) {
        if (specials.isEmpty()) {
            return;
        }
        MultiBufferSource.BufferSource buffer = specialBuffer();
        for (SpecialEntry entry : specials) {
            PoseStack ps = new PoseStack();
            ps.last().pose().set(entry.pose().pose());
            ps.last().normal().set(entry.pose().normal());
            // isItem=false -> RenderTypes.entityGlint(), the foil vanilla uses for model parts.
            VertexConsumer consumer = ItemFeatureRenderer.getFoilBuffer(buffer, entry.renderType(), false, true);
            entry.renderer().render(ps, consumer);
            buffer.endBatch();
        }
    }

    private static MultiBufferSource.BufferSource specialBuffer;

    private static MultiBufferSource.BufferSource specialBuffer() {
        if (specialBuffer == null) {
            SequencedMap<RenderType, ByteBufferBuilder> fixed = new LinkedHashMap<>();
            fixed.put(RenderTypes.entityGlint(), new ByteBufferBuilder(1536));
            fixed.put(RenderTypes.glint(), new ByteBufferBuilder(1536));
            fixed.put(RenderTypes.glintTranslucent(), new ByteBufferBuilder(1536));
            specialBuffer = MultiBufferSource.immediateWithBuffers(fixed, new ByteBufferBuilder(4096));
        }
        return specialBuffer;
    }
}
