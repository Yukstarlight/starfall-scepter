package com.starfall.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.starfall.Starfall;
import java.util.Optional;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;

/**
 * Two lightweight world-space pipelines for all scepter visuals:
 * GLOW is additive light (portals swirls, beams, stars), DARK is normal alpha for the abyss cores.
 */
public final class StarfallRenderPipelines {
	public static final RenderPipeline GLOW = RenderPipelines.register(build("starfall_glow",
			new ColorTargetState(BlendFunction.LIGHTNING)));
	public static final RenderPipeline DARK = RenderPipelines.register(build("starfall_dark",
			new ColorTargetState(BlendFunction.TRANSLUCENT)));
	/** Real 3D sky-dome pipeline for the animated Van Gogh sky, rendered by Minecraft's own frame. */
	public static final RenderPipeline STARRY_SKY = RenderPipelines.register(RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
			.withLocation(Starfall.id("pipeline/starry_sky"))
			.withVertexShader(Starfall.id("core/starry_sky"))
			.withFragmentShader(Starfall.id("core/starry_sky"))
			.withBindGroupLayout(BindGroupLayouts.PROJECTION)
			.withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
			.withBindGroupLayout(BindGroupLayouts.SAMPLER0)
			.withVertexBinding(0, DefaultVertexFormat.POSITION)
			.withPrimitiveTopology(PrimitiveTopology.QUADS)
			.withCull(false)
			.withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
			.withDepthStencilState(Optional.empty())
			.build());

	private StarfallRenderPipelines() {
	}

	/** Forces class initialization so both pipelines are registered during client mod init. */
	public static void initialize() {
	}

	private static RenderPipeline build(String name, ColorTargetState colorTarget) {
		return RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
				.withLocation(Starfall.id("pipeline/" + name))
				.withVertexShader(Starfall.id("core/starfall_effect"))
				.withFragmentShader(Starfall.id("core/starfall_effect"))
				.withBindGroupLayout(BindGroupLayouts.PROJECTION)
				.withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
				.withBindGroupLayout(BindGroupLayouts.SAMPLER0)
				.withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
				.withPrimitiveTopology(PrimitiveTopology.QUADS)
				.withCull(false)
				.withColorTargetState(colorTarget)
				.withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
				.build();
	}
}
