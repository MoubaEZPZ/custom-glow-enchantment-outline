package com.mouba.custom_glow_enchantment_outline.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mouba.custom_glow_enchantment_outline.client.CurrentItem;
import com.mouba.custom_glow_enchantment_outline.client.OutlineDeferred;
import com.mouba.custom_glow_enchantment_outline.client.OutlineRenderer;
import net.minecraft.client.model.object.equipment.ShieldModel;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.special.ShieldSpecialRenderer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.sprite.SpriteGetter;
import net.minecraft.client.resources.model.sprite.SpriteId;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BannerPatternLayers;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.util.LightCoordsUtil;

/**
 * THIRD-PERSON only: shield equivalent of {@code TridentSpecialRendererMixin}. Captures the
 * shield's base model (handle + plate) at submit HEAD so the deferred pass can redraw it over the
 * outline. The base plate/handle use a texture-atlas sprite, so the replay wraps the buffer with
 * {@code sprite.wrap}. Banner patterns (drawn separately by BannerRenderer) are NOT replayed -- a
 * patterned shield shows its base over the outline but not the colored pattern; acceptable for the
 * rare banner-shield case. First person is handled immediately via {@code LayerRenderStateMixin}.
 */
@Mixin(ShieldSpecialRenderer.class)
public abstract class ShieldSpecialRendererMixin {

    @Shadow
    @Final
    private SpriteGetter sprites;

    @Shadow
    @Final
    private ShieldModel model;

    /** Fullbright the shield when it has an outline (first person + third-person mid-world).
     *  packedLight is the first int arg of submit. */
    @ModifyVariable(method = "submit", at = @At("HEAD"), ordinal = 0, argsOnly = true)
    private int custom_glow_enchantment_outline$fullbright(int packedLight) {
        if (OutlineRenderer.shouldOutline(CurrentItem.stack(), CurrentItem.context())) {
            return LightCoordsUtil.FULL_BRIGHT;
        }
        return packedLight;
    }

    @Inject(method = "submit", at = @At("HEAD"))
    private void custom_glow_enchantment_outline$captureItem(
            DataComponentMap components, PoseStack poseStack,
            SubmitNodeCollector collector, int packedLight, int packedOverlay, boolean flag,
            int outlineColor, CallbackInfo ci) {
        if (OutlineRenderer.NATIVE_OUTLINE) {
            return; // native glowing-outline; no deferred model replay needed
        }
        // First person captures to the HAND list in both modes. Under vanilla the normal special
        // model is otherwise flushed before the inline outline, so this final replay keeps it in
        // front; under shaders it accompanies the deferred outline replay as before.
        ItemStack stack = CurrentItem.stack();
        if (!OutlineRenderer.shouldOutline(stack, CurrentItem.context())) {
            return;
        }
        BannerPatternLayers patterns = components != null
                ? components.getOrDefault(DataComponents.BANNER_PATTERNS, BannerPatternLayers.EMPTY)
                : BannerPatternLayers.EMPTY;
        DyeColor dye = components != null ? components.get(DataComponents.BASE_COLOR) : null;
        boolean hasPattern = !patterns.layers().isEmpty() || dye != null;
        SpriteId material = hasPattern ? Sheets.SHIELD_BASE : Sheets.SHIELD_BASE_NO_PATTERN;
        RenderType renderType = this.model.renderType(material.atlasLocation());
        TextureAtlasSprite sprite = this.sprites.get(material);
        ShieldModel m = this.model;
        OutlineDeferred.SpecialItemRenderer renderer = (ps, buffer) -> {
            VertexConsumer wrapped = sprite.wrap(buffer);
            m.handle().render(ps, wrapped, LightCoordsUtil.FULL_BRIGHT, packedOverlay, -1);
            m.plate().render(ps, wrapped, LightCoordsUtil.FULL_BRIGHT, packedOverlay, -1);
        };
        if (CurrentItem.handPhase()) {
            OutlineDeferred.captureHandSpecialItem(poseStack, renderType, renderer);
        } else {
            OutlineDeferred.captureSpecialItem(poseStack, renderType, renderer);
        }
    }
}
