package com.mouba.custom_glow_enchantment_outline.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mouba.custom_glow_enchantment_outline.client.CurrentItem;
import com.mouba.custom_glow_enchantment_outline.client.OutlineDeferred;
import com.mouba.custom_glow_enchantment_outline.client.OutlineRenderer;
import net.minecraft.client.model.object.equipment.ShieldModel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.special.ShieldSpecialRenderer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.Material;
import net.minecraft.client.resources.model.MaterialSet;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BannerPatternLayers;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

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
    private MaterialSet materials;

    @Shadow
    @Final
    private ShieldModel model;

    /** Fullbright the shield when it has an outline (first person + third-person mid-world).
     *  packedLight is the first int arg of submit. */
    @ModifyVariable(method = "submit", at = @At("HEAD"), ordinal = 0, argsOnly = true)
    private int custom_glow_enchantment_outline$fullbright(int packedLight) {
        if (OutlineRenderer.shouldOutline(CurrentItem.stack(), CurrentItem.context())) {
            return LightTexture.FULL_BRIGHT;
        }
        return packedLight;
    }

    @Inject(method = "submit", at = @At("HEAD"))
    private void custom_glow_enchantment_outline$captureItem(
            DataComponentMap components, ItemDisplayContext displayContext, PoseStack poseStack,
            SubmitNodeCollector collector, int packedLight, int packedOverlay, boolean flag,
            int outlineColor, CallbackInfo ci) {
        if (OutlineRenderer.NATIVE_OUTLINE) {
            return; // native glowing-outline; no deferred model replay needed
        }
        // Vanilla first person submits the special outline INLINE (see LayerRenderStateMixin) and the
        // native model renders over it by itself -> no replay capture here. Capturing + redrawing the
        // model there instead duplicated the native draw and painted over the native glint (shield lost
        // its glint, trident flickered). Shader first person captures to the HAND list; third person to
        // WORLD.
        boolean shader = com.mouba.custom_glow_enchantment_outline.client.IrisCompat.isShaderPackInUse();
        if (CurrentItem.handPhase() && !shader) {
            return;
        }
        ItemStack stack = CurrentItem.stack();
        if (!OutlineRenderer.shouldOutline(stack, CurrentItem.context())) {
            return;
        }
        BannerPatternLayers patterns = components != null
                ? components.getOrDefault(DataComponents.BANNER_PATTERNS, BannerPatternLayers.EMPTY)
                : BannerPatternLayers.EMPTY;
        DyeColor dye = components != null ? components.get(DataComponents.BASE_COLOR) : null;
        boolean hasPattern = !patterns.layers().isEmpty() || dye != null;
        Material material = hasPattern ? ModelBakery.SHIELD_BASE : ModelBakery.NO_PATTERN_SHIELD;
        RenderType renderType = this.model.renderType(material.atlasLocation());
        TextureAtlasSprite sprite = this.materials.get(material);
        ShieldModel m = this.model;
        OutlineDeferred.SpecialItemRenderer renderer = (ps, buffer) -> {
            ps.scale(1.0f, -1.0f, -1.0f);
            VertexConsumer wrapped = sprite.wrap(buffer);
            m.handle().render(ps, wrapped, LightTexture.FULL_BRIGHT, packedOverlay, -1);
            m.plate().render(ps, wrapped, LightTexture.FULL_BRIGHT, packedOverlay, -1);
        };
        if (CurrentItem.handPhase()) {
            OutlineDeferred.captureHandSpecialItem(poseStack, renderType, renderer);
        } else {
            OutlineDeferred.captureSpecialItem(poseStack, renderType, renderer);
        }
    }
}
