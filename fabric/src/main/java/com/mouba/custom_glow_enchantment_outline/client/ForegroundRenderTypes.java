package com.mouba.custom_glow_enchantment_outline.client;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.CompareOp;
import com.mouba.custom_glow_enchantment_outline.CustomGlowEnchantmentOutline;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.OutputTarget;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.resources.Identifier;

/**
 * Render types used only by the final first-person item repaint. 26.2 batches the outline and the
 * item through independent feature renderers, so a later submit order alone cannot guarantee that
 * the item wins the depth test. These pipelines keep vanilla's item/entity shaders and textures,
 * but make the final native model pass unconditionally win and write depth.
 */
public final class ForegroundRenderTypes {

    private static final RenderPipeline ITEM_CUTOUT_PIPELINE =
            RenderPipeline.builder(RenderPipelines.ITEM_SNIPPET)
                    .withLocation(Identifier.fromNamespaceAndPath(
                            CustomGlowEnchantmentOutline.MODID,
                            "pipeline/foreground_item_cutout"))
                    .withShaderDefine("ALPHA_CUTOUT", 0.1F)
                    .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, true))
                    .build();

    private static final RenderPipeline ITEM_TRANSLUCENT_PIPELINE =
            RenderPipeline.builder(RenderPipelines.ITEM_SNIPPET)
                    .withLocation(Identifier.fromNamespaceAndPath(
                            CustomGlowEnchantmentOutline.MODID,
                            "pipeline/foreground_item_translucent"))
                    .withShaderDefine("ALPHA_CUTOUT", 0.1F)
                    .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                    .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, true))
                    .build();

    private static final RenderPipeline ENTITY_SOLID_PIPELINE =
            RenderPipeline.builder(RenderPipelines.ENTITY_SNIPPET)
                    .withLocation(Identifier.fromNamespaceAndPath(
                            CustomGlowEnchantmentOutline.MODID,
                            "pipeline/foreground_entity_solid"))
                    .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, true))
                    .build();

    private static final Map<Identifier, RenderType> ITEM_CUTOUT = new ConcurrentHashMap<>();
    private static final Map<Identifier, RenderType> ITEM_TRANSLUCENT = new ConcurrentHashMap<>();
    private static final Map<Identifier, RenderType> ENTITY_SOLID = new ConcurrentHashMap<>();

    static {
        // Iris identifies hand programs by pipeline identity in 26.2. Explicitly give the cloned
        // vanilla pipelines the same programs their originals receive in the first-person pass.
        IrisCompat.assignPipeline(ITEM_CUTOUT_PIPELINE, "HAND_CUTOUT_DIFFUSE");
        IrisCompat.assignPipeline(ITEM_TRANSLUCENT_PIPELINE, "HAND_TRANSLUCENT");
        IrisCompat.assignPipeline(ENTITY_SOLID_PIPELINE, "HAND_CUTOUT");
    }

    private ForegroundRenderTypes() {
    }

    public static RenderType itemCutout(Identifier atlas) {
        return ITEM_CUTOUT.computeIfAbsent(atlas, texture -> RenderType.create(
                "custom_glow_enchantment_outline_foreground_item_cutout",
                RenderSetup.builder(ITEM_CUTOUT_PIPELINE)
                        .withTexture("Sampler0", texture)
                        .useLightmap()
                        .useOverlay()
                        .affectsCrumbling()
                        .setOutline(RenderSetup.OutlineProperty.AFFECTS_OUTLINE)
                        .createRenderSetup()));
    }

    public static RenderType itemTranslucent(Identifier atlas) {
        return ITEM_TRANSLUCENT.computeIfAbsent(atlas, texture -> RenderType.create(
                "custom_glow_enchantment_outline_foreground_item_translucent",
                RenderSetup.builder(ITEM_TRANSLUCENT_PIPELINE)
                        .withTexture("Sampler0", texture)
                        .setOutputTarget(OutputTarget.ITEM_ENTITY_TARGET)
                        .useLightmap()
                        .useOverlay()
                        .affectsCrumbling()
                        .sortOnUpload()
                        .setOutline(RenderSetup.OutlineProperty.AFFECTS_OUTLINE)
                        .createRenderSetup()));
    }

    public static RenderType entitySolid(Identifier texture) {
        return ENTITY_SOLID.computeIfAbsent(texture, location -> RenderType.create(
                "custom_glow_enchantment_outline_foreground_entity_solid",
                RenderSetup.builder(ENTITY_SOLID_PIPELINE)
                        .withTexture("Sampler0", location)
                        .useLightmap()
                        .useOverlay()
                        .affectsCrumbling()
                        .setOutline(RenderSetup.OutlineProperty.AFFECTS_OUTLINE)
                        .createRenderSetup()));
    }

    /** Reuses every native quad verbatim and changes only its final-pass render type. */
    public static List<BakedQuad> foregroundQuads(List<BakedQuad> source) {
        return source.stream().map(ForegroundRenderTypes::foregroundQuad).toList();
    }

    private static BakedQuad foregroundQuad(BakedQuad quad) {
        BakedQuad.MaterialInfo material = quad.materialInfo();
        RenderType foreground = material.itemRenderType().hasBlending()
                ? itemTranslucent(material.sprite().atlasLocation())
                : itemCutout(material.sprite().atlasLocation());
        // Vanilla BakedQuad/MaterialInfo have no NeoForge extras (bakedNormals/bakedColors/
        // ambientOcclusion): rebuild with the vanilla ctors only.
        BakedQuad.MaterialInfo foregroundMaterial = new BakedQuad.MaterialInfo(
                material.sprite(), material.layer(), foreground, material.tintIndex(),
                material.shade(), material.lightEmission());
        return new BakedQuad(
                quad.position0(), quad.position1(), quad.position2(), quad.position3(),
                quad.packedUV0(), quad.packedUV1(), quad.packedUV2(), quad.packedUV3(),
                quad.direction(), foregroundMaterial);
    }
}
