package com.mouba.custom_glow_enchantment_outline.client;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.List;
import java.util.function.UnaryOperator;
import net.minecraft.client.gui.Font;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.gizmos.DrawableGizmoPrimitives;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Quaternionf;
import org.jspecify.annotations.Nullable;

/**
 * Preserves a special renderer's complete native submission (base, banner layers and foil) while
 * moving all of its relative orders after the hand outline.
 */
public final class OffsetSubmitNodeCollector implements SubmitNodeCollector {

    private final SubmitNodeCollector delegate;
    private final int offset;
    private final UnaryOperator<RenderType> renderTypeMapper;

    public OffsetSubmitNodeCollector(SubmitNodeCollector delegate, int offset) {
        this(delegate, offset, UnaryOperator.identity());
    }

    public OffsetSubmitNodeCollector(SubmitNodeCollector delegate, int offset,
            UnaryOperator<RenderType> renderTypeMapper) {
        this.delegate = delegate;
        this.offset = offset;
        this.renderTypeMapper = renderTypeMapper;
    }

    private OrderedSubmitNodeCollector base() {
        return this.delegate.order(this.offset);
    }

    @Override
    public OrderedSubmitNodeCollector order(int order) {
        return this.delegate.order(this.offset + order);
    }

    @Override
    public void submitShadow(PoseStack poseStack, float radius, List<EntityRenderState.ShadowPiece> pieces) {
        this.base().submitShadow(poseStack, radius, pieces);
    }

    @Override
    public void submitNameTag(PoseStack poseStack, @Nullable Vec3 attachment, int offset,
            Component name, boolean seeThrough, int lightCoords, CameraRenderState camera) {
        this.base().submitNameTag(poseStack, attachment, offset, name, seeThrough, lightCoords, camera);
    }

    @Override
    public void submitText(PoseStack poseStack, float x, float y, FormattedCharSequence text,
            boolean shadow, Font.DisplayMode displayMode, int lightCoords, int color,
            int backgroundColor, int outlineColor) {
        this.base().submitText(poseStack, x, y, text, shadow, displayMode, lightCoords,
                color, backgroundColor, outlineColor);
    }

    @Override
    public void submitFlame(PoseStack poseStack, EntityRenderState state, Quaternionf rotation) {
        this.base().submitFlame(poseStack, state, rotation);
    }

    @Override
    public void submitLeash(PoseStack poseStack, EntityRenderState.LeashState state) {
        this.base().submitLeash(poseStack, state);
    }

    @Override
    public <S> void submitModel(Model<? super S> model, S state, PoseStack poseStack,
            RenderType renderType, int lightCoords, int overlayCoords, int tintedColor,
            @Nullable TextureAtlasSprite sprite, int outlineColor,
            ModelFeatureRenderer.@Nullable CrumblingOverlay overlay) {
        this.base().submitModel(model, state, poseStack, this.renderTypeMapper.apply(renderType), lightCoords, overlayCoords,
                tintedColor, sprite, outlineColor, overlay);
    }

    @Override
    public void submitMovingBlock(PoseStack poseStack, MovingBlockRenderState state, int outlineColor) {
        this.base().submitMovingBlock(poseStack, state, outlineColor);
    }

    @Override
    public void submitBlockModel(PoseStack poseStack, RenderType renderType,
            List<BlockStateModelPart> parts, int[] tintLayers, int lightCoords,
            int overlayCoords, int outlineColor) {
        this.base().submitBlockModel(poseStack, this.renderTypeMapper.apply(renderType), parts, tintLayers,
                lightCoords, overlayCoords, outlineColor);
    }

    @Override
    public void submitBreakingBlockModel(PoseStack poseStack, List<BlockStateModelPart> parts,
            int progress) {
        this.base().submitBreakingBlockModel(poseStack, parts, progress);
    }

    @Override
    public void submitShapeOutline(PoseStack poseStack, VoxelShape shape, RenderType renderType,
            int color, float width, boolean afterTerrain) {
        this.base().submitShapeOutline(poseStack, shape, this.renderTypeMapper.apply(renderType), color, width, afterTerrain);
    }

    @Override
    public void submitItem(PoseStack poseStack, ItemDisplayContext context, int lightCoords,
            int overlayCoords, int outlineColor, int[] tintLayers, List<BakedQuad> quads,
            ItemStackRenderState.FoilType foilType) {
        this.base().submitItem(poseStack, context, lightCoords, overlayCoords, outlineColor,
                tintLayers, quads, foilType);
    }

    @Override
    public void submitCustomGeometry(PoseStack poseStack, RenderType renderType,
            CustomGeometryRenderer renderer) {
        this.base().submitCustomGeometry(poseStack, this.renderTypeMapper.apply(renderType), renderer);
    }

    @Override
    public void submitQuadParticleGroup(QuadParticleRenderState particles) {
        this.base().submitQuadParticleGroup(particles);
    }

    @Override
    public void submitGizmoPrimitives(DrawableGizmoPrimitives.Group group,
            CameraRenderState camera, boolean onTop) {
        this.base().submitGizmoPrimitives(group, camera, onTop);
    }
}
