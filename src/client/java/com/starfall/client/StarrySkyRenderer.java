package com.starfall.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import com.starfall.Starfall;
import java.util.Optional;
import java.util.OptionalDouble;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelTerrainRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import org.joml.Vector4f;

/**
 * Draws the living Van Gogh sky as a real 3D dome inside Minecraft's own level frame.
 *
 * <p>SkyRenderer (vanilla) paints the normal sky first. Our handler runs in
 * {@code LevelRenderEvents.BEFORE_RENDER_PASS}, opens a short render pass on the main target and
 * overlays an inward-facing 3D sphere (36x18 quads) at the camera. The dome carries an
 * equirectangular texture collaged from the real brushwork of Van Gogh's Starry Night (swirls,
 * ringed stars, crescent moon, hills, village, cypresses) wrapped 360 degrees around the world.
 * The vertex shader rotates the mesh with {@code ModelViewMat}, and the fragment shader spins the
 * painted swirls in place, so every feature has a fixed world direction and moves in perspective
 * as you look around. During the finale it stays behind the collapsing portals until detonation.
 */
public final class StarrySkyRenderer {
	private static final Identifier SKY_TEXTURE_ID = Starfall.id("textures/effect/starry_dome.png");
	private static final StagedVertexBuffer SKY_BUFFER = new StagedVertexBuffer(() -> "Starfall 3D sky dome", RenderType.SMALL_BUFFER_SIZE);
	private static final int LON_STEPS = 36;
	private static final int LAT_STEPS = 18;

	private StarrySkyRenderer() {
	}

	public static void register() {
		LevelRenderEvents.BEFORE_RENDER_PASS.register(StarrySkyRenderer::render);
	}

	private static void render(LevelTerrainRenderContext context) {
		int stage = StarfallClientState.stage();
		boolean finale = stage == StarfallClientState.STAGE_FINALE && !StarfallClientState.finaleBoomTriggered();
		if (stage != StarfallClientState.STAGE_SKY && !finale) {
			return;
		}

		long now = Util.getMillis();
		float blend;
		if (finale) {
			blend = 1.0F;
		} else {
			float fadeIn = clamp01((now - StarfallClientState.stageStartMs()) / 900.0F);
			float fadeOut = 1.0F;
			long end = StarfallClientState.stageEndMs();
			if (end > 0L) {
				fadeOut = clamp01((end - now) / 900.0F);
			}
			blend = fadeIn * fadeOut;
		}
		if (blend <= 0.002F) {
			return;
		}

		RenderPipeline pipeline = StarfallRenderPipelines.STARRY_SKY;
		VertexFormat format = pipeline.getVertexFormatBinding(0);
		if (format == null) {
			return;
		}

		// Make sure the dome texture is uploaded before the render pass is opened: lazy texture
		// loads submit their own GPU commands and must not run inside an active pass.
		AbstractTexture skyTexture = Minecraft.getInstance().getTextureManager().getTexture(SKY_TEXTURE_ID);

		// Build the sky dome mesh (camera-relative; the vertex shader rotates it by ModelViewMat).
		StagedVertexBuffer.Draw draw = SKY_BUFFER.appendDraw(format, PrimitiveTopology.QUADS);
		VertexConsumer vc = SKY_BUFFER.getVertexBuilder(draw);
		for (int lat = 0; lat < LAT_STEPS; lat++) {
			double a0 = Math.toRadians(-90.0 + lat * 180.0 / LAT_STEPS);
			double a1 = Math.toRadians(-90.0 + (lat + 1) * 180.0 / LAT_STEPS);
			float y0 = (float) Math.sin(a0);
			float y1 = (float) Math.sin(a1);
			float r0 = (float) Math.cos(a0);
			float r1 = (float) Math.cos(a1);
			for (int lon = 0; lon < LON_STEPS; lon++) {
				double b0 = Math.toRadians(lon * 360.0 / LON_STEPS);
				double b1 = Math.toRadians((lon + 1) * 360.0 / LON_STEPS);
				float sx0 = (float) Math.sin(b0);
				float cz0 = (float) Math.cos(b0);
				float sx1 = (float) Math.sin(b1);
				float cz1 = (float) Math.cos(b1);
				vc.addVertex(r0 * sx0, y0, r0 * cz0);
				vc.addVertex(r0 * sx1, y0, r0 * cz1);
				vc.addVertex(r1 * sx1, y1, r1 * cz1);
				vc.addVertex(r1 * sx0, y1, r1 * cz0);
			}
		}
		SKY_BUFFER.upload();

		try {
			RenderTarget target = context.gameRenderer().mainRenderTarget();
			try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
					() -> "Starfall 3D starry sky",
					target.getColorTextureView(),
					Optional.empty(),
					target.getDepthTextureView(),
					OptionalDouble.empty())) {
				RenderSystem.bindDefaultUniforms(pass);
				pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
				GpuBufferSlice transforms = RenderSystem.getDynamicUniforms()
						.writeTransform(RenderSystem.getModelViewMatrixCopy(), new Vector4f(1.0F, 1.0F, 1.0F, blend));
				pass.setUniform("DynamicTransforms", transforms);
				// Repeat horizontally so the 360-degree seam wraps, clamp vertically at the poles.
				pass.setUniform("Sampler0", skyTexture.getTextureView(),
						RenderSystem.getSamplerCache().getSampler(AddressMode.REPEAT, AddressMode.CLAMP_TO_EDGE,
								FilterMode.LINEAR, FilterMode.LINEAR, false));
				StagedVertexBuffer.ExecuteInfo info = SKY_BUFFER.getExecuteInfo(draw);
				if (info != null) {
					pass.setVertexBuffer(0, info.vertexBuffer().slice());
					pass.setIndexBuffer(info.indexBuffer(), info.indexType());
					pass.drawIndexed(info.indexCount(), 1, info.firstIndex(), info.baseVertex(), 0);
				}
			}
		} finally {
			SKY_BUFFER.endFrame();
		}
	}

	private static float clamp01(float value) {
		return Math.max(0.0F, Math.min(1.0F, value));
	}
}
