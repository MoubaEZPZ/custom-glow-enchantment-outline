package com.mouba.custom_glow_enchantment_outline.client;

import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Captures the outline (and, for the item-in-front redraw, the item's own geometry) and REPLAYS it
 * immediately at a controlled point, drawing the mod's custom hull directly rather than through
 * the submit-node collector (which flushes at a point we don't control).
 * <p>
 * Two capture buckets, replayed at one point each, both using the SAME "paper-doll" redraw
 * ({@link #drawList}): outline hull -> redraw the item's own quads over it (so the item stays in
 * front) -> redraw the enchantment glint (if any) at the same biased pose -> shader-only full-volume
 * depth stamp.
 * <ul>
 *   <li><b>World / third person</b> ({@code PENDING}): Vanilla -> {@link #onAfterWeather}.
 *       Shader -> the HEAD of the translucent terrain group render, before water (Iris phase
 *       {@code TERRAIN_TRANSLUCENT} is already active there, so the custom hull actually renders;
 *       a NeoForge stage event would be at Iris phase NONE = invisible).
 *   <li><b>Hand / first person</b> ({@code HAND_PENDING}): {@link #finishHandAfterItem} runs at the
 *       RETURN of {@code FeatureRenderDispatcher.renderAllFeatures} -- i.e. AFTER the first-person
 *       arm and the native held item (including Punchy's own hand submissions, which flush into the
 *       same feature pass) have already drawn. The paper-doll redraw then lands the outline hull
 *       over the arm, and the redrawn item (biased toward the camera) fully in front of the outline,
 *       in both shader and no-shader modes.
 * </ul>
 * Redraw DRAW ORDER, identical for both buckets: (1) outline color (hull); (2) the item's own quads
 * redrawn over it so the item stays in front; (3) the enchantment glint redrawn at the same biased
 * pose right after the item base, so its {@code CompareOp.EQUAL} depth test matches; (4)
 * trident/shield models redrawn (special renderer); (5) shader-only full-volume depth stamp, so
 * later translucent composites respect it.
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
        PENDING.add(paperDoll(poseStack, stack, outlineQuads, itemQuads, tintLayers, light, overlay,
                foilType));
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
        HAND_PENDING.add(paperDoll(poseStack, stack, outlineQuads, itemQuads, tintLayers, light, overlay,
                foilType));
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
    public static void onAfterWeather(RenderLevelStageEvent.AfterWeather event) {
        if (!IrisCompat.isShaderPackInUse()) {
            drawPending();
        }
    }

    /** World/third-person replay. */
    public static void drawPending() {
        drawList(PENDING, SPECIAL_PENDING, false, false);
    }

    /**
     * First-person replay: run at the RETURN of {@code FeatureRenderDispatcher.renderAllFeatures},
     * after the first-person arm and the native hand item (including Punchy's own hand submissions,
     * which flush into the same feature pass) have already drawn. Uses the exact same paper-doll
     * redraw as the world/third-person path ({@link #drawList}, {@code handBias=true}): outline hull
     * -> item redraw (biased toward the camera so it wins depth against the already-drawn native
     * item) -> glint redraw -> special models -> shader-only depth stamp. {@link #drawList} already
     * handles the empty-check and clears both buckets.
     */
    /**
     * First-person SHADER replay via the SUBMIT-NODE path (the fix for both the see-through outline
     * AND the item not coming to the front under Iris 26.2). Reproduces the pixel-perfect third-person
     * {@code drawList} recipe -- hull color (no depth write) -> item redraw -> glint -> depth stamp --
     * but through {@code submitCustomGeometry} so everything is flushed by Iris' own hand feature
     * dispatcher during the HAND_SOLID phase (opaque, depth-written solid gbuffer; an immediate
     * post-flush draw instead lands in a fogged/translucent overlay state).
     * <p>
     * Crucially, {@code SimpleFeatureRenderPhase} draws the solid phase in FEATURE-TYPE-ID order, and
     * {@code CustomFeatureRenderer}'s id is HIGHER than {@code ItemFeatureRenderer}'s -- so ALL custom
     * geometry (our hull) is drawn AFTER the native item, which is why the native item can never win
     * on its own. We therefore REDRAW the item as custom geometry too, submitted after the hull: within
     * the custom-geometry group submit order is preserved, so hull -> item-redraw puts the item back in
     * front. FULL_BRIGHT so the redraw glows like the outline; the glint is replayed over it.
     */
    public static void submitHandShader(net.minecraft.client.renderer.SubmitNodeCollector collector,
            PoseStack poseStack, ItemStack stack, List<Hull> outlineQuads,
            List<BakedQuad> itemQuads, int[] tintLayers, int light, int overlay,
            ItemStackRenderState.FoilType foilType) {
        if (itemQuads == null || itemQuads.isEmpty()) {
            return;
        }
        // HULL-EXPANSION outline, drawn through the ITEM'S OWN render type (gbuffers_hand), NOT the
        // BASIC_COLOR program. Complementary treats gbuffers_basic like the block-selection box (always
        // on top of the hand item), so no order/depth trick can push a basic hull behind the item; the
        // item program has no such behaviour, so an item-shader hull composites behind the item by
        // depth/order like normal geometry. We submit the item's own quads, SCALED UP in x/y around the
        // model centre (8,8) and tinted the outline colour, at order(-1). executeSolid walks orders via
        // a sorted AVL tree, so order -1 (the enlarged silhouette) draws entirely before order 0 (the
        // native item), which then paints over it -- the native item stays in front (with its own
        // glint), the enlarged tinted silhouette peeks out around it as the outline halo.
        OrderedSubmitNodeCollector hull = collector.order(-1);
        float thickness = OutlineRenderer.thicknessPixels(stack);
        float scale = (16.0f + 2.0f * thickness) / 16.0f;
        int outlineColor = OutlineRenderer.outlineColorArgb(stack);

        PoseStack expanded = new PoseStack();
        expanded.last().pose().set(poseStack.last().pose());
        expanded.last().normal().set(poseStack.last().normal());
        expanded.translate(8.0, 8.0, 0.0);
        expanded.scale(scale, scale, 1.0f);
        expanded.translate(-8.0, -8.0, 0.0);

        Map<RenderType, List<BakedQuad>> quadsByType = new LinkedHashMap<>();
        for (BakedQuad quad : itemQuads) {
            quadsByType.computeIfAbsent(quad.materialInfo().itemRenderType(), ignored -> new ArrayList<>())
                    .add(quad);
        }
        for (Map.Entry<RenderType, List<BakedQuad>> group : quadsByType.entrySet()) {
            hull.submitCustomGeometry(expanded, group.getKey(), (pose, consumer) -> {
                QuadInstance instance = new QuadInstance();
                instance.setLightCoords(LightCoordsUtil.FULL_BRIGHT);
                instance.setOverlayCoords(overlay);
                instance.setColor(outlineColor);
                for (BakedQuad quad : group.getValue()) {
                    consumer.putBakedQuad(pose, quad, instance);
                }
            });
        }
    }

    public static void finishHandAfterItem() {
        // PUNCHY FIX: Iris renders the hand in a SOLID then a TRANSLUCENT pass. Vanilla only submits a
        // solid held item (so we replay once, in the solid pass), but Punchy re-renders the held item
        // in BOTH passes -- so without this guard the outline replays a second time in the translucent
        // pass, where the BASIC_COLOR hull composites ON TOP of the item (the "outline over item, only
        // under shader + Punchy" bug). Replay ONLY in the solid pass; in the translucent pass just drop
        // the (duplicate) capture.
        if (IrisCompat.isHandTranslucentPass()) {
            HAND_PENDING.clear();
            HAND_SPECIAL_PENDING.clear();
            return;
        }
        // handBias=false: match the third-person path exactly (which is pixel-perfect). The redrawn
        // item is drawn AFTER the native item at the SAME depth; item render types test
        // GREATER_THAN_OR_EQUAL (reversed-Z), so equal-depth passes and the later redraw wins by
        // draw order without z-fighting. The old +0.002 camera bias only DISALIGNED the redraw from
        // the outline silhouette (traced for the un-shifted item), letting the hull peek over the
        // item edge -- that was the "item not 100% in front" in first person.
        drawList(HAND_PENDING, HAND_SPECIAL_PENDING, true, false);
    }

    /** 26.2 no longer exposes Tesselator/RenderType.draw. Build a short-lived mesh, upload it and
     *  issue the prepared RenderType immediately so replay order stays identical to 26.1.2. */
    private static void drawImmediate(RenderType renderType, VertexFormat format,
            Consumer<VertexConsumer> emitter) {
        try (ByteBufferBuilder bytes = new ByteBufferBuilder(4096)) {
            BufferBuilder builder = new BufferBuilder(bytes, PrimitiveTopology.QUADS, format);
            emitter.accept(builder);
            MeshData built = builder.build();
            if (built == null) {
                return;
            }
            try (MeshData mesh = built;
                    GpuBuffer vertices = RenderSystem.getDevice().createBuffer(
                            () -> "Custom glow immediate vertices",
                            GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST,
                            mesh.vertexBuffer())) {
                RenderSystem.AutoStorageIndexBuffer indices =
                        RenderSystem.getSequentialBuffer(mesh.drawState().primitiveTopology());
                renderType.prepare().drawFromBuffer(vertices, indices.getBuffer(mesh.drawState().indexCount()),
                        indices.type(), 0, 0, mesh.drawState().indexCount());
            }
        }
    }

    private static void drawList(List<Entry> entries, List<SpecialEntry> specials, boolean hand,
            boolean handBias) {
        if (entries.isEmpty() && specials.isEmpty()) {
            return;
        }
        if (IrisCompat.isShaderPackInUse()) {
            // One POSITION_COLOR volume, classified as BASIC_COLOR by Iris; NO depth write. Full 3D box
            // then the item redraw over it (the redraw is what keeps the item in front of the hull) --
            // the exact 26.1.2 recipe, same for hand and world. The redraw's toward-camera bias also
            // makes it strictly win the depth test over the NATIVE item at the same pose, so it fully
            // covers it (no z-fight double image on 3D models like the trident/totem under Punchy).
            drawImmediate(HullRenderTypes.shaderColor(false), DefaultVertexFormat.POSITION_COLOR, b -> {
                for (Entry entry : entries) {
                    for (Hull q : entry.outlineQuads()) {
                        OutlineRenderer.boxShaderColor(b, entry.outlinePose(), entry.stack(), 1.0f, q);
                    }
                }
            });
            drawItems(entries, handBias);
            drawSpecials(specials, handBias);
            // Final invisible full-volume Z stamp: prevents foliage, water, weather and shader
            // composites geometrically behind any visible outline face from bleeding through.
            drawImmediate(HullRenderTypes.depth(), DefaultVertexFormat.POSITION_COLOR, b -> {
                for (Entry entry : entries) {
                    for (Hull q : entry.outlineQuads()) {
                        OutlineRenderer.box(b, entry.outlinePose(), entry.stack(), 1.0f, q);
                    }
                }
            });
            entries.clear();
            specials.clear();
            return;
        }
        // VANILLA: outline (custom hull, no depth write) then REDRAW the item over it so it stays in
        // front (the hull would otherwise paint over the already-buffered item).
        drawImmediate(OutlineRenderer.hullRenderType(), DefaultVertexFormat.POSITION_COLOR, b -> {
            for (Entry entry : entries) {
                for (Hull q : entry.outlineQuads()) {
                    OutlineRenderer.box(b, entry.outlinePose(), entry.stack(), 1.0f, q);
                }
            }
        });
        drawItems(entries, handBias);
        drawSpecials(specials, handBias);
        entries.clear();
        specials.clear();
    }

    /** Redraw each paper-doll item's own quads (FULL_BRIGHT) at its captured pose. */
    private static void drawItems(List<Entry> entries, boolean biasTowardCamera) {
        for (Entry entry : entries) {
            if (entry.itemQuads() == null || entry.itemQuads().isEmpty()) {
                continue;
            }
            Map<RenderType, List<BakedQuad>> quadsByType = new LinkedHashMap<>();
            for (BakedQuad quad : entry.itemQuads()) {
                quadsByType.computeIfAbsent(quad.materialInfo().itemRenderType(), ignored -> new ArrayList<>())
                        .add(quad);
            }
            PoseStack.Pose itemPose = entry.itemPose().copy();
            if (biasTowardCamera) {
                itemPose.pose().translateLocal(0.0f, 0.0f, 0.002f);
            }
            for (Map.Entry<RenderType, List<BakedQuad>> group : quadsByType.entrySet()) {
                drawImmediate(group.getKey(), DefaultVertexFormat.ENTITY, itemBuilder -> {
                    QuadInstance instance = new QuadInstance();
                    instance.setLightCoords(LightCoordsUtil.FULL_BRIGHT);
                    instance.setOverlayCoords(entry.overlay());
                    for (BakedQuad quad : group.getValue()) {
                        int tintIndex = quad.materialInfo().tintIndex();
                        int[] tints = entry.tintLayers();
                        instance.setColor(tintIndex >= 0 && tints != null && tintIndex < tints.length
                                ? tints[tintIndex] : -1);
                        itemBuilder.putBakedQuad(itemPose, quad, instance);
                    }
                });
            }
            // Glint replay: the base pass above just wrote depth at itemPose, so the glint's
            // CompareOp.EQUAL test matches only if replayed immediately after, at the SAME
            // (biased) pose. POSITION_TEX has no color/light attributes of its own to fight with.
            if (entry.foilType() != null && entry.foilType() != ItemStackRenderState.FoilType.NONE) {
                drawImmediate(RenderTypes.glint(), DefaultVertexFormat.POSITION_TEX, glintBuilder -> {
                    QuadInstance glintInstance = new QuadInstance();
                    glintInstance.setLightCoords(LightCoordsUtil.FULL_BRIGHT);
                    glintInstance.setOverlayCoords(entry.overlay());
                    glintInstance.setColor(-1);
                    for (BakedQuad quad : entry.itemQuads()) {
                        glintBuilder.putBakedQuad(itemPose, quad, glintInstance);
                    }
                });
            }
        }
    }

    /** Redraw each trident/shield special model at its captured pose. */
    private static void drawSpecials(List<SpecialEntry> specials, boolean biasTowardCamera) {
        for (SpecialEntry entry : specials) {
            PoseStack ps = new PoseStack();
            ps.last().pose().set(entry.pose().pose());
            ps.last().normal().set(entry.pose().normal());
            if (biasTowardCamera) {
                ps.last().pose().translateLocal(0.0f, 0.0f, 0.002f);
            }
            drawImmediate(entry.renderType(), DefaultVertexFormat.ENTITY,
                    specialBuilder -> entry.renderer().render(ps, specialBuilder));
            // Enchantment glint for the special model: vanilla resubmits the SAME model through
            // RenderTypes.entityGlint() (POSITION_TEX, EQUAL depth) right after the base pass. Every
            // captured special is enchanted (shouldOutline gates on that), so always replay the foil
            // -- otherwise trident/shield keep their model but lose the glint the paper-doll items
            // get. Drawn at the same pose, immediately after the base, so the glint's EQUAL depth
            // test matches the model just written.
            drawImmediate(RenderTypes.entityGlint(), DefaultVertexFormat.POSITION_TEX,
                    glintBuilder -> entry.renderer().render(ps, glintBuilder));
        }
    }
}
