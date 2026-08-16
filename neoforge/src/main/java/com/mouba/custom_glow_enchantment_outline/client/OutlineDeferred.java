package com.mouba.custom_glow_enchantment_outline.client;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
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
            @Nullable RenderType itemRenderType, int light, int overlay,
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
            RenderType itemRenderType, int light, int overlay, ItemStackRenderState.FoilType foilType) {
        PENDING.add(paperDoll(poseStack, stack, outlineQuads, itemQuads, itemRenderType, light, overlay, foilType));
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
            RenderType itemRenderType, int light, int overlay, ItemStackRenderState.FoilType foilType) {
        HAND_PENDING.add(paperDoll(poseStack, stack, outlineQuads, itemQuads, itemRenderType, light, overlay, foilType));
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
            RenderType itemRenderType, int light, int overlay, ItemStackRenderState.FoilType foilType) {
        PoseStack.Pose itemPose = poseStack.last().copy();
        poseStack.pushPose();
        poseStack.scale(1.0f / 16.0f, 1.0f / 16.0f, 1.0f / 16.0f);
        PoseStack.Pose outlinePose = poseStack.last().copy();
        poseStack.popPose();
        return new Entry(outlinePose, outlineQuads, stack, itemPose, itemQuads, itemRenderType, light, overlay,
                foilType);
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
    public static void onAfterWeather(RenderLevelStageEvent.AfterWeather event) {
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
            drawItems(entries);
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
        // BUG-A FIX (needs in-game verification): write the specials' true depth BEFORE the hull draws
        // -- see drawSpecialDepthPrepass's doc. Vanilla-path only; the shader branch above is untouched.
        drawSpecialDepthPrepass(specials);
        // VANILLA: outline (custom hull, no depth write) then REDRAW the item over it so it stays in
        // front (the hull would otherwise paint over the already-buffered item).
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
        drawItems(entries);
        drawSpecials(specials);
        entries.clear();
        specials.clear();
    }

    /** Redraw each paper-doll item's own quads (FULL_BRIGHT) at its captured pose. */
    private static void drawItems(List<Entry> entries) {
        for (Entry entry : entries) {
            if (entry.itemQuads() == null || entry.itemQuads().isEmpty()) {
                continue;
            }
            BufferBuilder itemBuilder = Tesselator.getInstance()
                    .begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.NEW_ENTITY);
            for (BakedQuad quad : entry.itemQuads()) {
                itemBuilder.putBulkData(entry.itemPose(), quad, 1.0f, 1.0f, 1.0f, 1.0f,
                        LightTexture.FULL_BRIGHT, entry.overlay());
            }
            MeshData itemMesh = itemBuilder.build();
            if (itemMesh != null) {
                entry.itemRenderType().draw(itemMesh);
            }
            // Glint replay: the base pass above wrote the item's depth at itemPose, so the glint's
            // EQUAL depth test (GLINT pipeline) matches only if replayed immediately after at the SAME
            // pose. Without this the redrawn item loses its enchantment glint (third person, and first
            // person under a shader, both go through this redraw; first-person vanilla keeps the native
            // glint since it never goes through this deferred path). GLINT's pipeline vertex format is
            // POSITION_TEX (net.minecraft.client.renderer.RenderPipelines#GLINT) -- putBulkData still
            // writes the right elements into a POSITION_TEX buffer because VertexConsumer's default
            // addVertex no-ops setColor/setOverlay/setLight/setNormal for elements absent from the
            // buffer's format (BufferBuilder.beginElement returns -1 and skips them), so only
            // position+uv actually land.
            if (entry.foilType() != null && entry.foilType() != ItemStackRenderState.FoilType.NONE) {
                BufferBuilder glintBuilder = Tesselator.getInstance()
                        .begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
                for (BakedQuad quad : entry.itemQuads()) {
                    glintBuilder.putBulkData(entry.itemPose(), quad, 1.0f, 1.0f, 1.0f, 1.0f,
                            LightTexture.FULL_BRIGHT, entry.overlay());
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
     *  into {@code ItemRenderer.getFoilBuffer(...)}, a {@code VertexMultiConsumer} that fans the same
     *  vertices into the glint render type AND the base one at the same time (and for the shield, the
     *  atlas sprite wraps that combined consumer -- which is exactly what our shield capture lambda
     *  does with the buffer it is handed). Earlier attempts drew a separate glint mesh through
     *  {@code RenderTypes.entityGlint()} by hand: the shield then got sprite-remapped UVs on the glint
     *  texture (glint invisible) and the trident got a second, differently-mapped copy fighting the
     *  native one (the "glint and non-glint versions superimposed" flicker). Going through
     *  {@code getFoilBuffer} removes both problems -- and because these are the stock vanilla render
     *  types, Iris recognises them under a shader pack too.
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
            VertexConsumer consumer = ItemRenderer.getFoilBuffer(buffer, entry.renderType(), false, true);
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

    /** BUG-A FIX (needs in-game verification, vanilla/no-shader only): depth-only pre-pass of every
     *  captured special (trident/shield) model, drawn BEFORE the outline hull. {@code OutlineDeferred}'s
     *  own class docs already flag that the submit-node collector "flushes at a point we don't control"
     *  -- i.e. this class never actually trusts that the special's "natural" vanilla submission has
     *  already written its true depth into the Z-buffer by the time this replay runs; drawItems doesn't
     *  need this because a normal item's OWN redraw (drawItems) reliably passes LEQUAL and writes fresh
     *  depth+color regardless of what was in the buffer before. Writing the special's depth (color
     *  masked off, {@link HullRenderTypes#depth()}) at the SAME pose immediately before the hull draw
     *  guarantees the hull's LEQUAL test can only pass strictly outside the model's real surface, never
     *  across it, closing the timing gap without touching the hull geometry, cull settings, or the
     *  shader-mode branch (untouched). This is additive: if the real depth was already correct, this
     *  pre-pass just re-writes the same value. */
    private static void drawSpecialDepthPrepass(List<SpecialEntry> specials) {
        for (SpecialEntry entry : specials) {
            PoseStack ps = new PoseStack();
            ps.last().pose().set(entry.pose().pose());
            ps.last().normal().set(entry.pose().normal());
            // HullRenderTypes.depth()'s pipeline declares POSITION_COLOR (matches buildDepthStamp's
            // shader-mode stamp below) -- the mesh's vertex format must match what the pipeline
            // expects. Only position actually matters here (colorWrite is false on this pipeline); the
            // renderer's setColor/setUv/setOverlay/setLight/setNormal calls harmlessly no-op for the
            // elements POSITION_COLOR doesn't have.
            BufferBuilder depthBuilder = Tesselator.getInstance()
                    .begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            entry.renderer().render(ps, depthBuilder);
            MeshData depthMesh = depthBuilder.build();
            if (depthMesh != null) {
                HullRenderTypes.depth().draw(depthMesh);
            }
        }
    }
}
