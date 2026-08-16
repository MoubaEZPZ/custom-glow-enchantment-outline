package com.mouba.custom_glow_enchantment_outline.client;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mouba.custom_glow_enchantment_outline.CustomGlowEnchantmentOutline;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;

import java.util.Optional;

/**
 * The mod's two custom {@link RenderType}s for 1.21.11's RenderPipeline rendering (shader-JSON /
 * RegisterShaders are gone; pipelines are plain code-built objects, no registration event needed --
 * mirrors decorative_particle's ModShaders). Both use vanilla's {@code core/position_color} shader
 * (flat per-vertex color, no texture) on {@link RenderPipelines#MATRICES_PROJECTION_SNIPPET}
 * (world matrices, no fog -- the outline should stay bright, unfogged), modelled on vanilla's own
 * {@code DEBUG_FILLED_SNIPPET}.
 */
public final class HullRenderTypes {

    /** Flat color, alpha-blended, NO_CULL, NO depth write -- the item repaints over it by draw
     *  order. */
    private static final RenderPipeline HULL_PIPELINE = RenderPipeline.builder(RenderPipelines.MATRICES_PROJECTION_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath(CustomGlowEnchantmentOutline.MODID, "pipeline/hull"))
            .withVertexShader("core/position_color")
            .withFragmentShader("core/position_color")
            .withVertexFormat(DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS)
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
            .withCull(false)
            // LEQUAL depth test so the held item (which wrote its depth) wins where it's in front
            // -- essential for the third-person deferred replay, where item-in-front comes from
            // depth (not draw order). No depth WRITE so the item can repaint over it.
            .withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, false))
            .build();

    /** First-person foreground hull: same flat color, but its depth test ALWAYS passes so the
     *  outline lands on top of Punchy's re-rendered arm (which occludes the normal LEQUAL hull in
     *  vanilla first person). No depth write -- the foreground item repaint (also ALWAYS-pass) is
     *  drawn right after and covers the outline's inner sliver by draw order. */
    private static final RenderPipeline HULL_FOREGROUND_PIPELINE = RenderPipeline.builder(RenderPipelines.MATRICES_PROJECTION_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath(CustomGlowEnchantmentOutline.MODID, "pipeline/hull_foreground"))
            .withVertexShader("core/position_color")
            .withFragmentShader("core/position_color")
            .withVertexFormat(DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS)
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
            .withCull(false)
            .withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, false))
            .build();

    /** Depth writes only, no color -- invisible, only stamps the Z buffer (water/cloud fix). */
    private static final RenderPipeline DEPTH_PIPELINE = RenderPipeline.builder(RenderPipelines.MATRICES_PROJECTION_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath(CustomGlowEnchantmentOutline.MODID, "pipeline/hull_depth"))
            .withVertexShader("core/position_color")
            .withFragmentShader("core/position_color")
            .withVertexFormat(DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS)
            .withCull(false)
            .withColorTargetState(new ColorTargetState(Optional.empty(), ColorTargetState.WRITE_NONE))
            .withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, true))
            .build();

    /**
     * Opaque shader-pack hull using only position + vertex color. Iris maps it to its lightning
     * program: that program is full-bright and, crucially, has no usable face normal, so shader
     * packs cannot apply entity/cardinal lighting to individual sides of the 3D rim. Keeping blend
     * disabled also means overlapping box faces and corners remain exactly the same color.
     */
    private static RenderPipeline shaderColorPipeline(String name) {
        return RenderPipeline.builder(RenderPipelines.MATRICES_PROJECTION_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath(
                        CustomGlowEnchantmentOutline.MODID, "pipeline/" + name))
                .withVertexShader("core/position_color")
                .withFragmentShader("core/position_color")
                .withVertexFormat(DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS)
                // Exact state of 1.21.1's validated POSITION_COLOR RenderType. Vertex alpha is
                // always 1, so this remains fully opaque while following the same Iris path.
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withCull(false)
                .withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, false))
                .build();
    }

    private static final RenderPipeline SHADER_HAND_COLOR_PIPELINE =
            shaderColorPipeline("shader_hand_color");
    private static final RenderPipeline SHADER_WORLD_COLOR_PIPELINE =
            shaderColorPipeline("shader_world_color");

    private static final RenderType HULL = RenderType.create(
            "custom_glow_enchantment_outline_hull", RenderSetup.builder(HULL_PIPELINE).createRenderSetup());
    private static final RenderType HULL_FOREGROUND = RenderType.create(
            "custom_glow_enchantment_outline_hull_foreground", RenderSetup.builder(HULL_FOREGROUND_PIPELINE).createRenderSetup());
    private static final RenderType DEPTH = RenderType.create(
            "custom_glow_enchantment_outline_depth", RenderSetup.builder(DEPTH_PIPELINE).createRenderSetup());
    private static final RenderType SHADER_HAND_COLOR = RenderType.create(
            "custom_glow_enchantment_outline_shader_hand_color",
            RenderSetup.builder(SHADER_HAND_COLOR_PIPELINE).createRenderSetup());
    private static final RenderType SHADER_WORLD_COLOR = RenderType.create(
            "custom_glow_enchantment_outline_shader_world_color",
            RenderSetup.builder(SHADER_WORLD_COLOR_PIPELINE).createRenderSetup());

    static {
        // Iris 1.8.12 mapped GameRenderer.getPositionColorShader() to BASIC_COLOR in the working
        // 1.21.1 build. Reproduce that exact classification explicitly now that 1.21.11 no longer
        // auto-wraps unknown custom pipelines. Complementary then uses gbuffers_basic: the volume
        // itself becomes bright/blooming, while POSITION_COLOR supplies no per-face normals.
        IrisCompat.assignPipeline(SHADER_HAND_COLOR_PIPELINE, "BASIC_COLOR");
        IrisCompat.assignPipeline(SHADER_WORLD_COLOR_PIPELINE, "BASIC_COLOR");
        // Makes the invisible depth-only pipeline executable inside Iris. Its own write mask still
        // suppresses every color output; only the Z buffer is affected.
        IrisCompat.assignPipeline(DEPTH_PIPELINE, "BASIC_COLOR");
    }

    private HullRenderTypes() {
    }

    public static RenderType hull() {
        return HULL;
    }

    public static RenderType hullForeground() {
        return HULL_FOREGROUND;
    }

    public static RenderType depth() {
        return DEPTH;
    }

    public static RenderType shaderColor(boolean hand) {
        return hand ? SHADER_HAND_COLOR : SHADER_WORLD_COLOR;
    }

}
