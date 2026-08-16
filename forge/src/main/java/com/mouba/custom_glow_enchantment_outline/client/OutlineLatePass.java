package com.mouba.custom_glow_enchantment_outline.client;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.BlockItem;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HalfTransparentBlock;
import net.minecraft.world.level.block.StainedGlassPaneBlock;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;
import com.mojang.math.Matrix4f;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Late replay pass -- runs after the held item finished painting, before the translucent section
 * layer (water). See the 1.21.1 source for the full design notes; this is the 1.20.1 port (same
 * three-step replay: outline color over things behind it, item over outline, outline depth stamp;
 * a separate hand list for the first-person/Iris path).
 */
public final class OutlineLatePass {

    /** {@code model == null} means the item went through its custom renderer
     *  ({@code BlockEntityWithoutLevelRenderer}, e.g. the trident/shield). */
    private record Entry(Matrix4f outlinePose, List<OutlineSilhouette.Quad> quads, ItemStack stack,
            BakedModel model, Matrix4f itemPose, ItemTransforms.TransformType context, int light, int overlay) {
    }

    private static final List<Entry> PENDING = new ArrayList<>();
    private static final List<Entry> HAND_PENDING = new ArrayList<>();
    private static boolean handPhase;

    private static RenderType depthOnlyType;
    private static MultiBufferSource.BufferSource replayBuffer;

    private OutlineLatePass() {
    }

    public static void recordModel(Matrix4f outlinePose, List<OutlineSilhouette.Quad> quads,
            ItemStack stack, BakedModel model, Matrix4f itemPose, ItemTransforms.TransformType context,
            int light, int overlay) {
        route(new Entry(outlinePose, quads, stack, model, itemPose, context, light, overlay));
    }

    public static void recordCustom(Matrix4f outlinePose, List<OutlineSilhouette.Quad> quads,
            ItemStack stack, Matrix4f itemPose, ItemTransforms.TransformType context, int light, int overlay) {
        route(new Entry(outlinePose, quads, stack, null, itemPose, context, light, overlay));
    }

    private static void route(Entry entry) {
        if (handPhase) {
            HAND_PENDING.add(entry);
        } else if (!entry.context().firstPerson()) {
            PENDING.add(entry);
        }
    }

    /** New frame: drop anything a previous frame recorded but never replayed. */
    public static void onRenderStage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            PENDING.clear();
            HAND_PENDING.clear();
            handPhase = false;
        }
    }

    public static void beginHandPhase() {
        handPhase = true;
    }

    public static void endHandPhase() {
        handPhase = false;
    }

    /** Full replay of the first-person hand outlines, issued while the hand matrices + hand-pass
     *  depth target are still active (see {@code GameRendererMixin}). */
    public static void stampHandDepthNow() {
        replayList(HAND_PENDING);
        HAND_PENDING.clear();
    }

    public static boolean hasPendingHandOutlines() {
        return !HAND_PENDING.isEmpty();
    }

    public static void drawPending() {
        HAND_PENDING.clear();
        replayList(PENDING);
        PENDING.clear();
    }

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
     *  Step 3 (color=false): the same geometry depth-only, invisible. */
    private static void drawOutlines(List<Entry> entries, boolean color) {
        int quadCount = 0;
        for (Entry entry : entries) {
            quadCount += entry.quads().size();
        }
        if (quadCount == 0) {
            return;
        }
        BufferBuilder builder = Tesselator.getInstance().getBuilder();
        builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (Entry entry : entries) {
            for (OutlineSilhouette.Quad q : entry.quads()) {
                box(builder, entry.outlinePose(), color ? entry.stack() : null,
                        q.x1(), q.y1(), q.z1(), q.x2(), q.y2(), q.z2());
            }
        }
        // 1.19.2 RenderType.end takes camera coords for translucent sorting (no VertexSorting);
        // our geometry is already in view space and needs no distance sort, so (0,0,0).
        (color ? OutlineRenderer.hullRenderType() : depthOnlyType()).end(builder, 0, 0, 0);
    }

    /** Re-renders the item exactly as vanilla drew it, into {@link #replayBuffer()}, flushed
     *  synchronously. */
    private static void replayItem(Entry entry) {
        MultiBufferSource.BufferSource buffer = replayBuffer();
        PoseStack poseStack = new PoseStack();
        poseStack.mulPoseMatrix(entry.itemPose());
        ItemStack stack = entry.stack();
        if (entry.model() == null) {
            IClientItemExtensions.of(stack).getCustomRenderer()
                    .renderByItem(stack, entry.context(), poseStack, buffer, entry.light(), entry.overlay());
        } else {
            ItemRenderer itemRenderer = Minecraft.getInstance().getItemRenderer();
            boolean direct;
            if (entry.context() != ItemTransforms.TransformType.GUI && !entry.context().firstPerson()
                    && stack.getItem() instanceof BlockItem blockItem) {
                Block block = blockItem.getBlock();
                direct = !(block instanceof HalfTransparentBlock) && !(block instanceof StainedGlassPaneBlock);
            } else {
                direct = true;
            }
            boolean animatedTexture = stack.is(ItemTags.COMPASSES) || stack.is(Items.CLOCK);
            for (BakedModel pass : entry.model().getRenderPasses(stack, direct)) {
                for (RenderType renderType : pass.getRenderTypes(stack, direct)) {
                    VertexConsumer consumer;
                    if (animatedTexture && stack.hasFoil()) {
                        consumer = ItemRenderer.getCompassFoilBufferDirect(buffer, renderType, poseStack.last());
                    } else if (direct) {
                        consumer = ItemRenderer.getFoilBufferDirect(buffer, renderType, true, stack.hasFoil());
                    } else {
                        consumer = ItemRenderer.getFoilBuffer(buffer, renderType, true, stack.hasFoil());
                    }
                    itemRenderer.renderModelLists(pass, stack, entry.light(), entry.overlay(), poseStack, consumer);
                }
            }
        }
        buffer.endBatch();
    }

    /** Private Immediate for the item replay: every glint type gets its OWN FIXED buffer so a
     *  {@code VertexMultiConsumer} can hold a glint + base consumer open at once; {@code endBatch}
     *  flushes the shared base first, then the fixed glints.
     *  <p>
     *  ALL 1.19.2 glint types must be listed: {@code getFoilBufferDirect(noEntity=true)} uses
     *  {@code RenderType.glintDirect()}, and if a glint type is missing it falls back to the SHARED
     *  buffer -- the same buffer the item's own render type uses -- so
     *  {@code VertexMultiConsumer.create(shared, shared)} throws "Duplicate delegates" (crash seen
     *  on the enchanted shield/trident replay). */
    private static MultiBufferSource.BufferSource replayBuffer() {
        if (replayBuffer == null) {
            Map<RenderType, BufferBuilder> fixed = new LinkedHashMap<>();
            fixed.put(RenderType.glint(), new BufferBuilder(512));
            fixed.put(RenderType.glintDirect(), new BufferBuilder(512));
            fixed.put(RenderType.glintTranslucent(), new BufferBuilder(512));
            fixed.put(RenderType.entityGlint(), new BufferBuilder(512));
            fixed.put(RenderType.entityGlintDirect(), new BufferBuilder(512));
            fixed.put(RenderType.armorGlint(), new BufferBuilder(512));
            fixed.put(RenderType.armorEntityGlint(), new BufferBuilder(512));
            replayBuffer = MultiBufferSource.immediateWithBuffers(fixed, new BufferBuilder(4096));
        }
        return replayBuffer;
    }

    /** Depth writes only, no color output: invisible on screen, only stamps the Z buffer.
     *  RenderType.create / the RenderStateShard constants are widened to public by the mod's
     *  Access Transformer (package-private/protected in 1.20.1). */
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

    /** {@code stack == null} = depth pass (plain white); otherwise per-vertex outline colors. */
    private static void box(BufferBuilder builder, Matrix4f pose, ItemStack stack,
            float x1, float y1, float z1, float x2, float y2, float z2) {
        quad(builder, pose, stack, x1, y1, z1, x1, y2, z1, x1, y2, z2, x1, y1, z2); // -X
        quad(builder, pose, stack, x2, y1, z2, x2, y2, z2, x2, y2, z1, x2, y1, z1); // +X
        quad(builder, pose, stack, x1, y1, z1, x1, y1, z2, x2, y1, z2, x2, y1, z1); // -Y
        quad(builder, pose, stack, x1, y2, z2, x1, y2, z1, x2, y2, z1, x2, y2, z2); // +Y
        quad(builder, pose, stack, x2, y1, z1, x2, y2, z1, x1, y2, z1, x1, y1, z1); // -Z
        quad(builder, pose, stack, x1, y1, z2, x1, y2, z2, x2, y2, z2, x2, y1, z2); // +Z
    }

    private static void quad(BufferBuilder builder, Matrix4f pose, ItemStack stack,
            float x1, float y1, float z1, float x2, float y2, float z2,
            float x3, float y3, float z3, float x4, float y4, float z4) {
        builder.vertex(pose, x1, y1, z1).color(stack == null ? -1 : OutlineRenderer.colorAt(stack, y1, 1.0f)).endVertex();
        builder.vertex(pose, x2, y2, z2).color(stack == null ? -1 : OutlineRenderer.colorAt(stack, y2, 1.0f)).endVertex();
        builder.vertex(pose, x3, y3, z3).color(stack == null ? -1 : OutlineRenderer.colorAt(stack, y3, 1.0f)).endVertex();
        builder.vertex(pose, x4, y4, z4).color(stack == null ? -1 : OutlineRenderer.colorAt(stack, y4, 1.0f)).endVertex();
    }
}
