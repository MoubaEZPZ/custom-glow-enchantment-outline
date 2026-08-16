package com.mouba.custom_glow_enchantment_outline.client;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HalfTransparentBlock;
import net.minecraft.world.level.block.StainedGlassPaneBlock;
import com.mouba.custom_glow_enchantment_outline.mixin.ItemRendererAccessor;
import com.mojang.math.MatrixUtil;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.SequencedMap;

/**
 * Late replay pass, run in the ONLY provably safe window of the frame: after the held item has
 * completely finished painting ({@code Sheets.translucentCullBlockSheet} + glints flush at
 * decompile line ~1168 of {@code renderLevel}), before the translucent section layer (water)
 * renders. {@code LevelRendererMixin} calls {@link #drawPending()} there.
 * <p>
 * Why a replay at all: the outline never writes depth (the base pipeline's item-always-in-front
 * guarantee is pure draw order -- the item repaints over the outline), so ANYTHING drawn after
 * the outline paints over it regardless of geometry: mobs, chests, block entities, water, clouds.
 * Depth testing alone can't fix the outline in place either, because at grazing view angles an
 * outline bar near the silhouette legitimately sits IN FRONT of farther parts of the tilted item
 * along the same screen ray (the "cyan bar down the sword" failure family).
 * <p>
 * The pass therefore reproduces the base pipeline's draw-order trick, late, in three steps:
 * <ol>
 * <li><b>Color replay</b> of the outline through {@link OutlineRenderer#hullRenderType()} (depth
 * TEST on, depth write off): repaints the outline over every entity/chest/particle that is
 * geometrically BEHIND it (their stored depth is farther), while anything genuinely in front
 * still wins the depth test. This unavoidably also repaints the grazing-angle slices of the item
 * itself -- which step 2 immediately repairs.</li>
 * <li><b>Item replay</b>: the item is re-rendered at its recorded pose (bit-identical matrices,
 * so LEQUAL passes exactly on its own pixels) through a private synchronously-flushed Immediate,
 * repainting the item over the outline -- the same "item repaints last" guarantee as the base
 * pipeline, re-established after all entities. The base repaint also erases the original glint,
 * so the glint is replayed too (fixed glint buffers flush after the shared base buffer).</li>
 * <li><b>Depth stamp</b> (water/cloud fix, "take three", unchanged): the outline geometry is
 * replayed depth-only so water, clouds, weather and translucent particles depth-fail behind it.
 * Writing depth cannot erase pixels already painted.</li>
 * </ol>
 * On Fabulous graphics the depth stamp is inert (water depth-tests a copy taken earlier), but
 * steps 1-2 still run against the main target, so the entity fix works there too.
 * <p>
 * First-person / hand-phase draws are handled by the SAME three-step replay, but on a separate
 * list ({@link #HAND_PENDING}) issued from {@link #stampHandDepthNow()} at the point in Iris's
 * pipeline where the hand matrices + hand-pass depth target are still active. Without a shader
 * pack those entries are dropped (vanilla draws the hand after water/clouds with a cleared depth
 * buffer, so nothing can cover it).
 */
public final class OutlineLatePass {

    /** {@code model == null} means the item went through its custom renderer
     *  ({@code BlockEntityWithoutLevelRenderer}, e.g. the trident/shield) instead of the
     *  model-list path. */
    private record Entry(Matrix4f outlinePose, List<Hull> hulls, ItemStack stack,
            BakedModel model, Matrix4f itemPose, ItemDisplayContext context, int light, int overlay) {
    }

    private static final List<Entry> PENDING = new ArrayList<>();
    /** Outlines drawn during the HAND phase ({@code ItemInHandRenderer.renderHandsWithItems} --
     *  vanilla first person, and Punchy's re-rendered arm+item which uses THIRD_PERSON display
     *  contexts). Under a shader pack these get the SAME full replay (outline color, item over
     *  it, depth stamp) as world entries, but issued from {@link #stampHandDepthNow()} -- the
     *  point in Iris's pipeline where the hand projection + hand-pass depth target are still
     *  active, so the replay reproduces the hand position exactly (no matrix warp needed) and
     *  lands in the depth buffer the deferred fog/water/cloud composites read. Without a shader
     *  pack they are simply dropped ({@link #drawPending()}): vanilla draws the hand after
     *  water/clouds with a cleared depth buffer, so nothing can bleed over it. */
    private static final List<Entry> HAND_PENDING = new ArrayList<>();
    private static boolean handPhase;

    private static RenderType depthOnlyType;
    private static MultiBufferSource.BufferSource replayBuffer;

    private OutlineLatePass() {
    }

    /** Queue a model-list item (the ordinary paper-doll path). Both matrices must be COPIES:
     *  {@code outlinePose} = the full modelview the outline was drawn with (includes the /16
     *  model-space scale), {@code itemPose} = the same pose WITHOUT the /16 scale, i.e. exactly
     *  what vanilla passed to {@code renderModelLists}. */
    public static void recordModel(Matrix4f outlinePose, List<Hull> hulls,
            ItemStack stack, BakedModel model, Matrix4f itemPose, ItemDisplayContext context,
            int light, int overlay) {
        route(new Entry(outlinePose, hulls, stack, model, itemPose, context, light, overlay));
    }

    /** Queue a custom-renderer item (trident/shield): {@code itemPose} = the pose vanilla passed
     *  to {@code BlockEntityWithoutLevelRenderer.renderByItem}. */
    public static void recordCustom(Matrix4f outlinePose, List<Hull> hulls,
            ItemStack stack, Matrix4f itemPose, ItemDisplayContext context, int light, int overlay) {
        route(new Entry(outlinePose, hulls, stack, null, itemPose, context, light, overlay));
    }

    /** Hand-phase draws go to the hand list regardless of display context (Punchy's hand pass
     *  uses THIRD_PERSON contexts); outside the hand phase, first-person contexts have nothing to
     *  replay against and are dropped. */
    private static void route(Entry entry) {
        if (handPhase) {
            HAND_PENDING.add(entry);
        } else if (!entry.context().firstPerson()) {
            PENDING.add(entry);
        }
    }

    /** New frame: drop anything a previous frame recorded but never replayed. */
    public static void beginFrame() {
        PENDING.clear();
        HAND_PENDING.clear();
        handPhase = false;
    }

    /** Called by {@code ItemInHandRendererMixin} at the HEAD of {@code renderHandsWithItems}. */
    public static void beginHandPhase() {
        handPhase = true;
    }

    /** Called at the RETURN of {@code renderHandsWithItems}. Does NOT replay: at this point the
     *  hand item is still queued in Iris's unflushable batched buffer (it flushes at the
     *  {@code endBatch()} Iris calls AFTER this method returns), so replaying now would land the
     *  item under the not-yet-drawn hand. The replay is issued by {@link #stampHandDepthNow()}. */
    public static void endHandPhase() {
        handPhase = false;
    }

    /** Full replay of the first-person hand outlines (outline color, item over it, depth stamp),
     *  in the only correct window: after Iris flushed the hand item's color, before it restores
     *  the world projection ({@code GameRenderer.resetProjectionMatrix}). At that point the hand
     *  projection + hand modelview + hand-pass depth target are still active AND identical to
     *  what they were when the hand rendered, so the recorded poses reproduce the hand exactly --
     *  no matrix warp needed, same mechanism as the third-person {@link #drawPending()} path. The
     *  item redraw is what puts trident/shield (custom-renderer 3D models) back in front of their
     *  outline, and its solid depth + the depth stamp make the shader treat the whole thing as a
     *  near solid (no fog/water/cloud bleed). */
    public static void stampHandDepthNow() {
        replayList(HAND_PENDING);
        HAND_PENDING.clear();
    }

    public static boolean hasPendingHandOutlines() {
        return !HAND_PENDING.isEmpty();
    }

    /** Called by {@code LevelRendererMixin} right before the translucent section layer renders
     *  (with priority AFTER Iris's own injection there, which renders the solid hand). */
    public static void drawPending() {
        // Without a shader pack the hand list is never needed (vanilla draws the hand after
        // water/clouds with a cleared depth buffer); with one it is drained by stampHandDepthNow.
        // Drop it here either way so it can't leak into a later frame.
        HAND_PENDING.clear();
        replayList(PENDING);
        PENDING.clear();
    }

    /** The three-step replay (outline color over things behind -> item over outline -> outline
     *  depth stamp) against whichever list + active matrices are current. */
    private static void replayList(List<Entry> entries) {
        if (entries.isEmpty()) {
            return;
        }
        drawOutlines(entries, true);
        for (Entry entry : entries) {
            replayItem(entry);
        }
        drawOutlines(entries, false);
    }

    /** Step 1 (color=true): outline color through the hull type -- depth-tested, no depth write.
     *  Step 3 (color=false): the same geometry depth-only, full white, invisible. */
    private static void drawOutlines(List<Entry> entries, boolean color) {
        BufferBuilder builder = Tesselator.getInstance()
                .begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (Entry entry : entries) {
            for (Hull hull : entry.hulls()) {
                box(builder, entry.outlinePose(), color ? entry.stack() : null, hull);
            }
        }
        MeshData mesh = builder.build();
        if (mesh != null) {
            (color ? OutlineRenderer.hullRenderType() : depthOnlyType()).draw(mesh);
        }
    }

    /** Re-renders the item exactly as vanilla drew it (same pose, same model, same render-type
     *  and foil selection logic as {@code ItemRenderer.render}), into {@link #replayBuffer()},
     *  flushed synchronously. */
    private static void replayItem(Entry entry) {
        MultiBufferSource.BufferSource buffer = replayBuffer();
        PoseStack poseStack = new PoseStack();
        poseStack.mulPose(entry.itemPose());
        ItemStack stack = entry.stack();
        ItemRenderer itemRenderer = Minecraft.getInstance().getItemRenderer();
        ItemRendererAccessor itemRendererAccessor = (ItemRendererAccessor) itemRenderer;
        if (entry.model() == null) {
            BlockEntityWithoutLevelRenderer customRenderer =
                    itemRendererAccessor.customGlow$getBlockEntityRenderer();
            customRenderer.renderByItem(
                    stack, entry.context(), poseStack, buffer, entry.light(), entry.overlay());
        } else {
            // Same flag vanilla computes ("direct" buffer selection), verbatim.
            boolean direct;
            if (entry.context() != ItemDisplayContext.GUI && !entry.context().firstPerson()
                    && stack.getItem() instanceof BlockItem blockItem) {
                Block block = blockItem.getBlock();
                direct = !(block instanceof HalfTransparentBlock) && !(block instanceof StainedGlassPaneBlock);
            } else {
                direct = true;
            }
            boolean animatedTexture = stack.is(ItemTags.COMPASSES) || stack.is(Items.CLOCK);
            RenderType renderType = ItemBlockRenderTypes.getRenderType(stack, direct);
            VertexConsumer consumer;
            if (animatedTexture && stack.hasFoil()) {
                PoseStack.Pose foilPose = poseStack.last().copy();
                if (entry.context() == ItemDisplayContext.GUI) {
                    MatrixUtil.mulComponentWise(foilPose.pose(), 0.5F);
                } else if (entry.context().firstPerson()) {
                    MatrixUtil.mulComponentWise(foilPose.pose(), 0.75F);
                }
                consumer = ItemRenderer.getCompassFoilBuffer(buffer, renderType, foilPose);
            } else if (direct) {
                consumer = ItemRenderer.getFoilBufferDirect(buffer, renderType, true, stack.hasFoil());
            } else {
                consumer = ItemRenderer.getFoilBuffer(buffer, renderType, true, stack.hasFoil());
            }
            itemRendererAccessor.customGlow$renderModelLists(
                    entry.model(), stack, entry.light(), entry.overlay(), poseStack, consumer);
        }
        buffer.endBatch();
    }

    /** Private Immediate for the item replay. The glint types get FIXED buffers so
     *  {@code VertexMultiConsumer} can hold a glint consumer and the base consumer open at the
     *  same time (a single shared fallback would close the first when the second is requested);
     *  {@code endBatch()} flushes the shared base first, then the fixed glints over it -- the
     *  same relative order vanilla's own buffers flush in. */
    private static MultiBufferSource.BufferSource replayBuffer() {
        if (replayBuffer == null) {
            SequencedMap<RenderType, ByteBufferBuilder> fixed = new LinkedHashMap<>();
            fixed.put(RenderType.glint(), new ByteBufferBuilder(512));
            fixed.put(RenderType.entityGlintDirect(), new ByteBufferBuilder(512));
            fixed.put(RenderType.glintTranslucent(), new ByteBufferBuilder(512));
            fixed.put(RenderType.entityGlint(), new ByteBufferBuilder(512));
            replayBuffer = MultiBufferSource.immediateWithBuffers(fixed, new ByteBufferBuilder(4096));
        }
        return replayBuffer;
    }

    /** Depth writes only, no color output: invisible on screen, only stamps the Z buffer. */
    private static RenderType depthOnlyType() {
        if (depthOnlyType == null) {
            depthOnlyType = RenderType.create(
                    "custom_glow_enchantment_outline_depth",
                    DefaultVertexFormat.POSITION_COLOR,
                    VertexFormat.Mode.QUADS,
                    256,
                    RenderType.CompositeState.builder()
                            .setShaderState(RenderStateShard.POSITION_COLOR_SHADER)
                            .setCullState(RenderStateShard.NO_CULL)
                            .setWriteMaskState(RenderStateShard.DEPTH_WRITE)
                            .createCompositeState(false)
            );
        }
        return depthOnlyType;
    }

    /** {@code stack == null} = depth pass (plain white); otherwise per-vertex outline colors,
     *  resolved at replay time so RGB/alert modes match what the rest of the frame shows. */
    private static void box(BufferBuilder builder, Matrix4f pose, ItemStack stack, Hull hull) {
        for (int[] face : Hull.FACES) {
            quad(builder, pose, stack,
                    hull.x(face[0]), hull.y(face[0]), hull.z(face[0]),
                    hull.x(face[1]), hull.y(face[1]), hull.z(face[1]),
                    hull.x(face[2]), hull.y(face[2]), hull.z(face[2]),
                    hull.x(face[3]), hull.y(face[3]), hull.z(face[3]));
        }
    }

    private static void quad(BufferBuilder builder, Matrix4f pose, ItemStack stack,
            float x1, float y1, float z1, float x2, float y2, float z2,
            float x3, float y3, float z3, float x4, float y4, float z4) {
        builder.addVertex(pose, x1, y1, z1).setColor(stack == null ? -1 : OutlineRenderer.colorAt(stack, y1, 1.0f));
        builder.addVertex(pose, x2, y2, z2).setColor(stack == null ? -1 : OutlineRenderer.colorAt(stack, y2, 1.0f));
        builder.addVertex(pose, x3, y3, z3).setColor(stack == null ? -1 : OutlineRenderer.colorAt(stack, y3, 1.0f));
        builder.addVertex(pose, x4, y4, z4).setColor(stack == null ? -1 : OutlineRenderer.colorAt(stack, y4, 1.0f));
    }
}
