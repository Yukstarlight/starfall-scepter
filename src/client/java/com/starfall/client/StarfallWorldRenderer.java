package com.starfall.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import com.starfall.Starfall;
import com.starfall.client.StarfallClientState.BeamFx;
import com.starfall.client.StarfallClientState.ImpactFx;
import com.starfall.client.StarfallClientState.MeteorFx;
import com.starfall.effect.PortalLayout;
import com.starfall.effect.PortalLayout.PortalDef;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelTerrainRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * Draws every world-space scepter effect (27 abyssal eyes, beams, falling stars, shockwaves and the
 * finale singularity) with a single textured atlas and two custom pipelines.
 *
 * <p>26.3 rendering is split into extraction and drawing phases. We snapshot the client timeline in
 * {@code END_EXTRACTION}, build camera-relative quads in {@code BEFORE_RENDER_PASS}, and submit them
 * in our own render pass right after the main pass via {@code AFTER_RENDER_PASS}.
 */
public final class StarfallWorldRenderer {
	private static final Identifier ATLAS_ID = Starfall.id("textures/effect/starfall_atlas.png");
	private static final double FULL_CIRCLE = Math.PI * 2.0;
	private static final float GOLDEN_RATIO_ANGLE = 2.3999632F;

	private static final StagedVertexBuffer GLOW_BUFFER = new StagedVertexBuffer(() -> "Starfall glow", RenderType.BIG_BUFFER_SIZE);
	private static final StagedVertexBuffer DARK_BUFFER = new StagedVertexBuffer(() -> "Starfall dark", RenderType.SMALL_BUFFER_SIZE);
	private static final Vector4f WHITE = new Vector4f(1.0F, 1.0F, 1.0F, 1.0F);

	private static Snapshot snapshot;
	private static StagedVertexBuffer.Draw glowDraw;
	private static StagedVertexBuffer.Draw darkDraw;
	// The ground ring always sits on the real floor below the caster; this smooths its height across
	// steps/slabs and block-column changes so it never pops or jitters in Y.
	private static double smoothedGround;
	private static long groundSampleMs;
	private static int groundStage = -1;
	private static Object groundLevel;

	private StarfallWorldRenderer() {
	}

	public static void register() {
		LevelExtractionEvents.END_EXTRACTION.register(StarfallWorldRenderer::extract);
		LevelRenderEvents.BEFORE_RENDER_PASS.register(StarfallWorldRenderer::prepare);
		LevelRenderEvents.AFTER_RENDER_PASS.register(StarfallWorldRenderer::draw);
		LevelRenderEvents.END_MAIN.register(StarfallWorldRenderer::endFrame);
	}

	// ------------------------------------------------------------------ atlas regions and helper types

	private record Uv(float u0, float v0, float u1, float v1) {
	}

	private static Uv region(int x, int y, int w, int h) {
		return new Uv(x / 2048.0F, y / 1024.0F, (x + w) / 2048.0F, (y + h) / 1024.0F);
	}

	private static final Uv SWIRL = region(0, 0, 512, 512);
	private static final Uv IRIS = region(512, 0, 512, 512);
	private static final Uv CORE = region(0, 512, 512, 512);
	private static final Uv RING = region(512, 512, 512, 512);
	private static final Uv GLOW = region(1024, 0, 512, 512);
	private static final Uv STAR = region(1536, 0, 512, 512);
	private static final Uv BEAM = region(1024, 512, 1024, 128);
	private static final Uv DUST = region(1024, 640, 256, 256);

	private record Snapshot(long nowMs, Vec3 camPos, Vec3 camRight, Vec3 camUp, Vec3 camForward, double groundY,
			Vec3 anchor, float yaw, int stage, long stageStartMs, long stageEndMs, long finaleStartMs,
			boolean finaleBoomed, List<BeamFx> beams, List<MeteorFx> meteors, List<ImpactFx> impacts,
			Vec3 megaCenter, float megaProgress, boolean megaActive, boolean megaVisible, long megaDoneMs) {
	}

	private record Basis(Vec3 right, Vec3 up, Vec3 normal) {
	}

	// ------------------------------------------------------------------ frame phases

	private static void extract(LevelExtractionContext context) {
		long now = Util.getMillis();
		CameraRenderState camera = context.levelState().cameraRenderState;
		Quaternionf orientation = camera.orientation;
		Vector3f right = new Vector3f(1.0F, 0.0F, 0.0F).rotate(orientation);
		Vector3f up = new Vector3f(0.0F, 1.0F, 0.0F).rotate(orientation);
		Vector3f forward = new Vector3f(0.0F, 0.0F, -1.0F).rotate(orientation);

		int stage = StarfallClientState.stage();
		Vec3 anchor = StarfallClientState.anchor();
		float yaw = StarfallClientState.castYaw();
		// Follow the caster with per-frame render interpolation: the throne stays glued to the
		// player's smooth rendered position instead of snapping in 20 Hz tick steps.
		float partial = 0.0F;
		Entity caster = null;
		if ((stage == StarfallClientState.STAGE_ABYSS || stage == StarfallClientState.STAGE_SKY)
				&& StarfallClientState.casterId() >= 0) {
			caster = context.level().getEntity(StarfallClientState.casterId());
			if (caster != null) {
				partial = context.deltaTracker().getGameTimeDeltaPartialTick(true);
				anchor = caster.getPosition(partial);
				yaw = caster.getYRot(partial);
			}
		}
		// The magic circle is a ground ring: it stays on the floor directly beneath the caster and never
		// lifts off to hover under their feet. It looks downward from the caster's position (so ceilings,
		// overhangs and walls above never confuse it) and sits on the cave floor when underground.
		double targetGround;
		if (caster != null) {
			Vec3 from = caster.getPosition(0.0F);
			Vec3 to = caster.getPosition(1.0F);
			double g0 = groundBelow(context.level(), from.x, from.y, from.z);
			double g1 = groundBelow(context.level(), to.x, to.y, to.z);
			targetGround = Mth.lerp((double) partial, g0, g1);
		} else {
			targetGround = groundBelow(context.level(), anchor.x, anchor.y, anchor.z);
		}
		long dtMs = groundSampleMs == 0L ? 16L : Math.min(120L, Math.max(0L, now - groundSampleMs));
		if (groundLevel != context.level() || groundStage != stage || Math.abs(targetGround - smoothedGround) > 8.0) {
			smoothedGround = targetGround;
		} else {
			double k = 1.0 - Math.exp(-(dtMs / 1000.0) * 10.0);
			smoothedGround += (targetGround - smoothedGround) * k;
		}
		groundLevel = context.level();
		groundStage = stage;
		groundSampleMs = now;
		double ground = smoothedGround;

		// Make sure the effect atlas is uploaded before any render pass is opened. Lazy texture loads
		// submit their own GPU commands and crash if performed inside an active pass.
		Minecraft.getInstance().getTextureManager().getTexture(ATLAS_ID);

		snapshot = new Snapshot(
				now,
				camera.pos,
				new Vec3(right.x, right.y, right.z),
				new Vec3(up.x, up.y, up.z),
				new Vec3(forward.x, forward.y, forward.z),
				ground,
				anchor,
				yaw,
				stage,
				StarfallClientState.stageStartMs(),
				StarfallClientState.stageEndMs(),
				StarfallClientState.finaleStartMs(),
				StarfallClientState.finaleBoomTriggered(),
				List.copyOf(StarfallClientState.beams()),
				List.copyOf(StarfallClientState.meteors()),
				List.copyOf(StarfallClientState.impacts()),
				StarfallClientState.megaCenter(),
				StarfallClientState.megaProgress(),
				StarfallClientState.megaActive(),
				StarfallClientState.megaVisible(now),
				StarfallClientState.megaDoneMs()
		);
	}

	/**
	 * Height of the real floor directly below (x, y, z): above ground it is the column's surface, while
	 * under roofs/in caves it scans downward from the caster's feet for the first collision/fluid top.
	 */
	private static double groundBelow(ClientLevel level, double x, double y, double z) {
		int bx = Mth.floor(x);
		int bz = Mth.floor(z);
		int surface = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
		if (y >= surface - 0.2) {
			return surface + 0.07;
		}
		int minY = level.getMinY();
		int startY = Mth.floor(y - 0.05);
		for (int by = startY; by >= minY; by--) {
			BlockPos pos = new BlockPos(bx, by, bz);
			BlockState state = level.getBlockState(pos);
			if (state.isAir()) {
				continue;
			}
			if (!state.getFluidState().isEmpty()) {
				return by + state.getFluidState().getHeight(level, pos) + 0.07;
			}
			VoxelShape shape = state.getCollisionShape(level, pos);
			if (shape.isEmpty()) {
				continue;
			}
			double top = shape.max(Direction.Axis.Y);
			if (top > 0.0) {
				return by + top + 0.07;
			}
		}
		return y + 0.07;
	}

	private static void prepare(LevelTerrainRenderContext context) {
		glowDraw = null;
		darkDraw = null;
		Snapshot frame = snapshot;
		if (frame == null) {
			return;
		}

		boolean hasGlowStage = frame.stage != StarfallClientState.STAGE_IDLE || !frame.impacts.isEmpty()
				|| !frame.beams.isEmpty() || frame.megaVisible;
		if (!hasGlowStage && frame.meteors.isEmpty()) {
			return;
		}

		VertexFormat glowFormat = StarfallRenderPipelines.GLOW.getVertexFormatBinding(0);
		VertexFormat darkFormat = StarfallRenderPipelines.DARK.getVertexFormatBinding(0);
		if (glowFormat == null || darkFormat == null) {
			return;
		}

		StagedVertexBuffer.Draw gDraw = GLOW_BUFFER.appendDraw(glowFormat, PrimitiveTopology.QUADS);
		StagedVertexBuffer.Draw dDraw = DARK_BUFFER.appendDraw(darkFormat, PrimitiveTopology.QUADS);
		VertexConsumer glow = GLOW_BUFFER.getVertexBuilder(gDraw);
		VertexConsumer dark = DARK_BUFFER.getVertexBuilder(dDraw);

		Matrix4f pose = new Matrix4f().translation((float) -frame.camPos.x, (float) -frame.camPos.y,
				(float) -frame.camPos.z);
		buildGeometry(glow, dark, pose, frame);

		GLOW_BUFFER.upload();
		DARK_BUFFER.upload();
		glowDraw = gDraw;
		darkDraw = dDraw;
	}

	private static void draw(LevelRenderContext context) {
		if (glowDraw == null && darkDraw == null) {
			return;
		}
		RenderTarget target = context.gameRenderer().mainRenderTarget();
		AbstractTexture atlas = Minecraft.getInstance().getTextureManager().getTexture(ATLAS_ID);
		try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
				() -> "Starfall effects",
				target.getColorTextureView(),
				Optional.empty(),
				target.getDepthTextureView(),
				OptionalDouble.empty())) {
			RenderSystem.bindDefaultUniforms(pass);
			if (darkDraw != null) {
				drawBuffer(pass, DARK_BUFFER, darkDraw, StarfallRenderPipelines.DARK, atlas);
			}
			if (glowDraw != null) {
				drawBuffer(pass, GLOW_BUFFER, glowDraw, StarfallRenderPipelines.GLOW, atlas);
			}
		}
	}

	private static void drawBuffer(RenderPass pass, StagedVertexBuffer buffer, StagedVertexBuffer.Draw draw,
			RenderPipeline pipeline, AbstractTexture atlas) {
		StagedVertexBuffer.ExecuteInfo info = buffer.getExecuteInfo(draw);
		if (info == null) {
			return;
		}
		GpuBufferSlice transforms = RenderSystem.getDynamicUniforms()
				.writeTransform(RenderSystem.getModelViewMatrixCopy(), WHITE);
		pass.pushDebugGroup(() -> "Starfall effects");
		pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
		pass.setUniform("DynamicTransforms", transforms);
		pass.setUniform("Sampler0", atlas.getTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
		pass.setVertexBuffer(0, info.vertexBuffer().slice());
		pass.setIndexBuffer(info.indexBuffer(), info.indexType());
		pass.drawIndexed(info.indexCount(), 1, info.firstIndex(), info.baseVertex(), 0);
		pass.popDebugGroup();
	}

	private static void endFrame(LevelRenderContext context) {
		GLOW_BUFFER.endFrame();
		DARK_BUFFER.endFrame();
		glowDraw = null;
		darkDraw = null;
	}

	// ------------------------------------------------------------------ vertex helpers

	private static void vertex(VertexConsumer vc, Matrix4f pose, Vec3 pos, float u, float v, float r, float g,
			float b, float a) {
		vc.addVertex(pose, (float) pos.x, (float) pos.y, (float) pos.z)
				.setColor(r, g, b, Math.max(0.0F, Math.min(1.0F, a)))
				.setUv(u, v);
	}

	/** Quad in the plane span(right, up), centered at {@code center}. Texture V=0 is the top edge. */
	private static void addQuad(VertexConsumer vc, Matrix4f pose, Vec3 center, Vec3 right, Vec3 up, float halfW,
			float halfH, Uv uv, float r, float g, float b, float a) {
		if (a <= 0.002F || halfW <= 0.001F || halfH <= 0.001F) {
			return;
		}
		Vec3 bl = center.add(right.scale(-halfW)).add(up.scale(-halfH));
		Vec3 br = center.add(right.scale(halfW)).add(up.scale(-halfH));
		Vec3 tr = center.add(right.scale(halfW)).add(up.scale(halfH));
		Vec3 tl = center.add(right.scale(-halfW)).add(up.scale(halfH));
		vertex(vc, pose, bl, uv.u0(), uv.v1(), r, g, b, a);
		vertex(vc, pose, br, uv.u1(), uv.v1(), r, g, b, a);
		vertex(vc, pose, tr, uv.u1(), uv.v0(), r, g, b, a);
		vertex(vc, pose, tl, uv.u0(), uv.v0(), r, g, b, a);
	}

	private static void addRotatedQuad(VertexConsumer vc, Matrix4f pose, Vec3 center, Basis basis, float angle,
			float halfW, float halfH, Uv uv, float r, float g, float b, float a) {
		float c = (float) Math.cos(angle);
		float s = (float) Math.sin(angle);
		Vec3 right = basis.right.scale(c).add(basis.up.scale(s));
		Vec3 up = basis.up.scale(c).subtract(basis.right.scale(s));
		addQuad(vc, pose, center, right, up, halfW, halfH, uv, r, g, b, a);
	}

	/**
	 * Beam strip quad: U runs along start -> end, V runs across the beam width with the bright core at V=0.5.
	 */
	private static void addBeamQuad(VertexConsumer vc, Matrix4f pose, Vec3 start, Vec3 end, Vec3 side, float halfWidth,
			Uv uv, float r, float g, float b, float a) {
		if (a <= 0.002F || halfWidth <= 0.0005F) {
			return;
		}
		Vec3 s0 = start.subtract(side.scale(halfWidth));
		Vec3 s1 = start.add(side.scale(halfWidth));
		Vec3 e0 = end.subtract(side.scale(halfWidth));
		Vec3 e1 = end.add(side.scale(halfWidth));
		vertex(vc, pose, s0, uv.u0(), uv.v1(), r, g, b, a);
		vertex(vc, pose, s1, uv.u0(), uv.v0(), r, g, b, a);
		vertex(vc, pose, e1, uv.u1(), uv.v0(), r, g, b, a);
		vertex(vc, pose, e0, uv.u1(), uv.v1(), r, g, b, a);
	}

	private static Basis portalBasis(Vec3 center, Vec3 camPos) {
		Vec3 to = camPos.subtract(center);
		Vec3 flat = new Vec3(to.x, 0.0, to.z);
		if (flat.lengthSqr() < 1.0E-5) {
			flat = new Vec3(0.0, 0.0, 1.0);
		}
		flat = flat.normalize();
		Vec3 right = new Vec3(flat.z, 0.0, -flat.x);
		return new Basis(right, new Vec3(0.0, 1.0, 0.0), flat);
	}

	private static Basis cameraBasis(Snapshot frame) {
		return new Basis(frame.camRight, frame.camUp, frame.camForward);
	}

	private static Vec3 sideForSegment(Vec3 start, Vec3 end, Vec3 camPos, Vec3 fallback) {
		Vec3 dir = end.subtract(start);
		if (dir.lengthSqr() < 1.0E-6) {
			return fallback;
		}
		Vec3 mid = start.add(end).scale(0.5);
		Vec3 toCam = camPos.subtract(mid);
		Vec3 side = dir.cross(toCam);
		if (side.lengthSqr() < 1.0E-6) {
			side = dir.cross(fallback);
		}
		if (side.lengthSqr() < 1.0E-6) {
			return fallback;
		}
		return side.normalize();
	}

	private static float clamp01(float value) {
		return Math.max(0.0F, Math.min(1.0F, value));
	}

	private static float easeOutCubic(float x) {
		float inv = 1.0F - clamp01(x);
		return 1.0F - inv * inv * inv;
	}

	private static float easeOutQuint(float x) {
		float inv = 1.0F - clamp01(x);
		return 1.0F - inv * inv * inv * inv * inv;
	}

	private static float easeOutBack(float x) {
		float t = clamp01(x) - 1.0F;
		float c1 = 1.70158F;
		float c3 = c1 + 1.0F;
		return 1.0F + c3 * t * t * t + c1 * t * t;
	}

	private static float hash01(long seed, int salt) {
		long z = seed + salt * 0x9E3779B97F4A7C15L;
		z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
		z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
		z = z ^ (z >>> 31);
		return (z >>> 40 & 0xFFFFFF) / (float) 0xFFFFFF;
	}

	private static Vec3 rotateY(Vec3 v, double angle) {
		double c = Math.cos(angle);
		double s = Math.sin(angle);
		return new Vec3(v.x * c + v.z * s, v.y, -v.x * s + v.z * c);
	}

	// ------------------------------------------------------------------ geometry assembly

	private static void buildGeometry(VertexConsumer glow, VertexConsumer dark, Matrix4f pose, Snapshot frame) {
		long now = frame.nowMs;
		double t = now / 1000.0;

		for (ImpactFx impact : frame.impacts) {
			drawImpact(glow, dark, pose, frame, impact, now, t);
		}

		if (frame.megaVisible) {
			drawMegaAnnihilation(glow, pose, frame, now, t);
		}

		if (frame.stage == StarfallClientState.STAGE_ABYSS || frame.stage == StarfallClientState.STAGE_SKY
				|| (frame.stage == StarfallClientState.STAGE_FINALE && !frame.finaleBoomed)) {
			drawMandala(glow, pose, frame, now, t);
		}

		for (MeteorFx meteor : frame.meteors) {
			drawMeteor(glow, pose, frame, meteor, now, t);
		}

		if (frame.stage == StarfallClientState.STAGE_ABYSS || frame.stage == StarfallClientState.STAGE_SKY) {
			drawPortals(glow, dark, pose, frame, now, t);
			if (frame.stage == StarfallClientState.STAGE_SKY) {
				drawOrbitingDust(glow, pose, frame, t);
			}
		} else if (frame.stage == StarfallClientState.STAGE_FINALE && !frame.finaleBoomed) {
			drawFinaleCollapse(glow, dark, pose, frame, now, t);
		}

		for (BeamFx beam : frame.beams) {
			drawBeam(glow, pose, frame, beam, now, t);
		}
	}

	// ------------------------------------------------------------------ ground mandala

	private static void drawMandala(VertexConsumer glow, Matrix4f pose, Snapshot frame, long now, double t) {
		float fade = 1.0F;
		if (frame.stage == StarfallClientState.STAGE_FINALE) {
			float c = clamp01((now - frame.finaleStartMs) / 2050.0F);
			fade = (1.0F - c) * (1.0F - c);
		} else if (frame.stageEndMs > 0L && now > frame.stageEndMs - 1200L) {
			fade = clamp01((frame.stageEndMs - now) / 1200.0F);
		}
		if (fade <= 0.01F) {
			return;
		}
		float elapsedOut = clamp01((now - frame.stageStartMs) / 900.0F);
		float appear = easeOutCubic(elapsedOut) * fade;
		float collapse = frame.stage == StarfallClientState.STAGE_FINALE
				? 1.0F - 0.55F * clamp01((now - frame.finaleStartMs) / 2050.0F) : 1.0F;
		Vec3 center = new Vec3(frame.anchor.x, frame.groundY, frame.anchor.z);
		float r = 5.0F * collapse;

		float rotA = (float) (t * 0.35);
		Vec3 rightA = new Vec3(Math.cos(rotA), 0.0, Math.sin(rotA));
		Vec3 upA = new Vec3(-Math.sin(rotA), 0.0, Math.cos(rotA));
		addQuad(glow, pose, center, rightA, upA, r, r, SWIRL, 0.30F, 0.62F, 1.0F, 0.55F * appear);

		float rotB = (float) (-t * 0.52 + 0.5);
		Vec3 rightB = new Vec3(Math.cos(rotB), 0.0, Math.sin(rotB));
		Vec3 upB = new Vec3(-Math.sin(rotB), 0.0, Math.cos(rotB));
		addQuad(glow, pose, center, rightB, upB, r * 1.12F, r * 1.12F, RING, 0.42F, 0.80F, 1.0F, 0.80F * appear);

		float rotC = (float) (t * 0.75 + 1.1);
		Vec3 rightC = new Vec3(Math.cos(rotC), 0.0, Math.sin(rotC));
		Vec3 upC = new Vec3(-Math.sin(rotC), 0.0, Math.cos(rotC));
		addQuad(glow, pose, center, rightC, upC, r * 0.66F, r * 0.66F, IRIS, 0.38F, 0.78F, 1.0F, 0.72F * appear);

		if (frame.stage == StarfallClientState.STAGE_SKY) {
			float gold = 0.55F + 0.25F * (float) Math.sin(t * 2.2);
			addQuad(glow, pose, center, rightB, upB, r * 1.28F, r * 1.28F, RING, 1.0F, 0.80F, 0.36F, gold * appear);
		}
	}

	// ------------------------------------------------------------------ portals (stage 1 & 2)

	private static void drawPortals(VertexConsumer glow, VertexConsumer dark, Matrix4f pose, Snapshot frame, long now,
			double t) {
		double elapsedMs = now - frame.stageStartMs;
		float global = 1.0F;
		if (frame.stageEndMs > 0L && now > frame.stageEndMs - 1200L) {
			global = clamp01((frame.stageEndMs - now) / 1200.0F);
		}
		if (global <= 0.01F) {
			return;
		}

		int count = PortalLayout.PORTALS.size();
		for (int i = 0; i < count; i++) {
			PortalDef def = PortalLayout.PORTALS.get(i);
			float open = clamp01((float) ((elapsedMs - i * 45.0) / 680.0));
			if (open <= 0.002F) {
				continue;
			}
			float ob = Math.max(0.0F, easeOutBack(open));
			Vec3 center = PortalLayout.center(frame.anchor, frame.yaw, def)
					.add(0.0, Math.sin(t * 1.1 + def.phase()) * 0.14, 0.0);
			Basis basis = portalBasis(center, frame.camPos);
			float pulse = 0.90F + 0.10F * (float) Math.sin(t * 2.1 + def.phase() * 1.7);
			float halfW = (float) def.width() * 0.5F * ob * pulse;
			float halfH = halfW * (float) def.heightRatio();
			boolean sovereign = def.layer() == 0;
			boolean goldenAccent = frame.stage == StarfallClientState.STAGE_SKY && (sovereign || i % 5 == 2);
			float fadeIn = clamp01(open * 2.2F) * global;

			// Cold corona behind the eye.
			addQuad(glow, pose, center, frame.camRight, frame.camUp, halfW * 2.15F, halfH * 2.15F, GLOW,
					0.14F, 0.34F, 0.86F, (sovereign ? 0.34F : 0.24F) * fadeIn);
			if (sovereign) {
				// A restrained four-point star flare marks the crown jewel.
				addRotatedQuad(glow, pose, center, basis, (float) (t * 0.22),
						halfW * 2.5F, halfH * 2.5F, STAR, 0.30F, 0.62F, 1.0F, 0.34F * global);
			}

			// A dark, organic rim makes the eye read as a tear into the void instead of a flat decal.
			addRotatedQuad(dark, pose, center, basis, 0.35F, halfW * 1.17F, halfH * 1.17F, CORE,
					1.0F, 1.0F, 1.0F, 0.66F * fadeIn);
			addRotatedQuad(dark, pose, center, basis, 0.0F, halfW * 0.84F, halfH * 0.84F, CORE,
					1.0F, 1.0F, 1.0F, 0.985F * fadeIn);

			// Deep cobalt swirls, counter-rotating iris, never blown out to white.
			float sign = (i & 1) == 0 ? 1.0F : -1.0F;
			float spin = (float) (t * sign * (0.55 + 0.13 * Math.sin(def.phase())) + def.phase());
			addRotatedQuad(glow, pose, center, basis, spin, halfW * 1.06F, halfH * 1.06F, SWIRL,
					0.24F, 0.58F, 1.0F, 0.90F * global);
			addRotatedQuad(glow, pose, center, basis, -spin * 0.62F + 0.6F, halfW * 0.74F, halfH * 0.74F, SWIRL,
					0.08F, 0.26F, 0.82F, 0.54F * global);
			addRotatedQuad(glow, pose, center, basis, -spin * 1.18F + 1.2F, halfW * 1.18F, halfH * 1.18F, IRIS,
					0.26F, 0.66F, 1.0F, 0.72F * global);
			if (goldenAccent) {
				addRotatedQuad(glow, pose, center, basis, spin * 0.75F + 0.4F, halfW * 1.12F, halfH * 1.12F, IRIS,
						1.0F, 0.78F, 0.34F, 0.60F * global);
				addQuad(glow, pose, center, frame.camRight, frame.camUp, halfW * 0.36F, halfW * 0.36F, STAR,
						1.0F, 0.84F, 0.44F, (0.42F + 0.22F * (float) Math.sin(t * 2.6 + i)) * global);
			}

			// A cold glint deep inside the pupil.
			float glint = 0.18F + 0.14F * (float) Math.sin(t * 2.9 + def.phase() * 3.0);
			addQuad(glow, pose, center, frame.camRight, frame.camUp, halfW * 0.22F, halfW * 0.22F, DUST,
					0.72F, 0.92F, 1.0F, Math.max(0.0F, glint) * global);
		}
	}

	private static void drawOrbitingDust(VertexConsumer glow, Matrix4f pose, Snapshot frame, double t) {
		Vec3 behind = PortalLayout.behind(frame.yaw);
		Vec3 right = PortalLayout.right(frame.yaw);
		for (int k = 0; k < 22; k++) {
			double angle = k * GOLDEN_RATIO_ANGLE + t * (0.32 + (k % 5) * 0.05);
			double radius = 3.0 + (k % 6) * 1.05;
			double height = 1.0 + ((k * 7) % 23) * 0.30 + Math.sin(t * 1.2 + k) * 0.35;
			Vec3 pos = frame.anchor.add(right.scale(Math.cos(angle) * radius))
					.add(behind.scale(Math.sin(angle) * radius)).add(0.0, height, 0.0);
			float size = 0.24F + 0.12F * (float) Math.sin(t * 2.0 + k * 1.7);
			float alpha = 0.55F + 0.35F * (float) Math.sin(t * 1.6 + k * 2.3);
			boolean gold = k % 3 == 0;
			addRotatedQuad(glow, pose, pos, cameraBasis(frame), (float) (t * 0.6 + k),
					size, size, DUST,
					gold ? 1.0F : 0.55F, gold ? 0.84F : 0.86F, gold ? 0.42F : 1.0F,
					Math.max(0.0F, alpha));
		}
	}

	// ------------------------------------------------------------------ finale collapse + singularity

	private static void drawFinaleCollapse(VertexConsumer glow, VertexConsumer dark, Matrix4f pose, Snapshot frame,
			long now, double t) {
		float elapsed = Math.max(0.0F, (now - frame.finaleStartMs) / 1000.0F);
		float c = clamp01(elapsed / 2.05F);
		float ce = c * c * c;
		Vec3 behind = PortalLayout.behind(frame.yaw);
		Vec3 focus = frame.anchor.add(behind.scale(3.1)).add(0.0, 2.5, 0.0);

		int count = PortalLayout.PORTALS.size();
		for (int i = 0; i < count; i++) {
			PortalDef def = PortalLayout.PORTALS.get(i);
			Vec3 baseCenter = PortalLayout.center(frame.anchor, frame.yaw, def);
			Vec3 rel = baseCenter.subtract(focus);
			double swirlAngle = ce * 4.6 + def.phase() * 0.45;
			Vec3 center = focus.add(rotateY(rel, swirlAngle).scale(1.0 - ce * 0.93));
			float scale = 1.0F - ce * 0.90F;
			if (scale < 0.05F) {
				continue;
			}
			Basis basis = portalBasis(center, frame.camPos);
			float halfW = (float) def.width() * 0.55F * scale;
			float halfH = halfW * (float) def.heightRatio();
			float spin = (float) (elapsed * (1.0 + 5.0 * c) * ((i & 1) == 0 ? 1.0 : -1.0) + def.phase());
			float fade = 1.0F - c * 0.45F;

			addQuad(glow, pose, center, frame.camRight, frame.camUp, halfW * 2.0F, halfH * 2.0F, GLOW,
					0.30F, 0.58F, 1.0F, 0.28F * fade);
			addRotatedQuad(dark, pose, center, basis, 0.0F, halfW * 0.84F, halfH * 0.84F, CORE,
					1.0F, 1.0F, 1.0F, 0.95F * fade);
			addRotatedQuad(glow, pose, center, basis, spin, halfW * 1.15F, halfH * 1.15F, SWIRL,
					0.47F, 0.84F, 1.0F, 0.95F * fade);
			addRotatedQuad(glow, pose, center, basis, -spin * 1.2F, halfW * 1.26F, halfH * 1.26F, IRIS,
					0.62F, 0.55F, 1.0F, 0.78F * fade);
		}

		// The singularity growing at the focus.
		float grow = easeOutCubic(clamp01(elapsed / 1.85F));
		float size = 2.0F + 7.8F * grow;
		Basis cam = cameraBasis(frame);
		float pulse = 0.88F + 0.12F * (float) Math.sin(t * 8.0);

		addQuad(glow, pose, focus, cam.right, cam.up, size * 2.7F, size * 2.7F, GLOW, 0.34F, 0.58F, 1.0F, 0.52F);
		addQuad(glow, pose, focus, cam.right, cam.up, size * 2.2F, size * 2.2F, GLOW, 0.58F, 0.40F, 1.0F, 0.30F);
		addQuad(dark, pose, focus, cam.right, cam.up, size * 1.05F * pulse, size * 1.05F * pulse, CORE,
				1.0F, 1.0F, 1.0F, 0.985F);

		float spinA = (float) (elapsed * (1.6 + 3.2 * c));
		addRotatedQuad(glow, pose, focus, cam, spinA, size * 1.60F, size * 1.60F, SWIRL,
				0.50F, 0.86F, 1.0F, 0.95F);
		addRotatedQuad(glow, pose, focus, cam, -spinA * 1.55F + 0.6F, size * 1.95F, size * 1.95F, IRIS,
				0.72F, 0.55F, 1.0F, 0.80F);
		addRotatedQuad(glow, pose, focus, cam, spinA * 0.72F + 1.2F, size * 1.32F, size * 1.32F, SWIRL,
				1.0F, 0.80F, 0.40F, 0.50F);
		addRotatedQuad(glow, pose, focus, cam, -spinA * 0.5F, size * 2.25F, size * 2.25F, RING,
				0.65F, 0.82F, 1.0F, 0.72F);

		// Star streams spiralling into the event horizon.
		for (int k = 0; k < 20; k++) {
			float progress = ((elapsed * 1.15F + k / 20.0F) % 1.0F + 1.0F) % 1.0F;
			double radius = (1.0 - progress) * (size * 3.6 + 3.0) + size * 0.9;
			double angle = k * GOLDEN_RATIO_ANGLE + progress * 7.0 + elapsed * 2.2;
			Vec3 pos = focus.add(cam.right.scale(Math.cos(angle) * radius))
					.add(cam.up.scale(Math.sin(angle) * radius));
			float dust = 0.30F + 0.55F * (1.0F - progress);
			float alpha = (float) Math.sin(Math.PI * progress) * 0.95F;
			boolean gold = (k % 4) == 0;
			addQuad(glow, pose, pos, cam.right, cam.up, dust, dust, DUST,
					gold ? 1.0F : 0.55F, gold ? 0.82F : 0.85F, gold ? 0.40F : 1.0F, alpha);
		}

		// Runes of light pulled off the ground into the collapse.
		if (elapsed > 0.15F) {
			Vec3 groundFocus = new Vec3(focus.x, frame.groundY + 0.25, focus.z);
			Vec3 side = sideForSegment(groundFocus, focus, frame.camPos, frame.camRight);
			float alpha = clamp01(elapsed / 0.8F) * 0.65F;
			addBeamQuad(glow, pose, groundFocus, focus, side, 0.55F * (1.0F - c * 0.5F), BEAM,
					0.5F, 0.82F, 1.0F, alpha);
			addBeamQuad(glow, pose, groundFocus, focus, side, 0.22F * (1.0F - c * 0.5F), BEAM,
					1.0F, 1.0F, 1.0F, alpha);
		}
	}

	// ------------------------------------------------------------------ beams, meteors, impacts

	private static void drawBeam(VertexConsumer glow, Matrix4f pose, Snapshot frame, BeamFx beam, long now, double t) {
		float p = clamp01((now - beam.startMs()) / (float) beam.durationMs());
		if (p <= 0.0F || p >= 1.0F) {
			return;
		}
		float alpha = Math.min(1.0F, p * 14.0F) * (float) Math.pow(1.0F - p, 0.72F);
		float extend = easeOutCubic(clamp01(p * 7.0F));
		Vec3 end = beam.start().lerp(beam.end(), extend);
		Vec3 side = sideForSegment(beam.start(), end, frame.camPos, frame.camRight);
		float pulse = 1.0F + 0.16F * (float) Math.sin(t * 42.0 + beam.seed() * 0.003);
		float w = beam.width() * pulse;
		boolean gold = beam.variant() == 1;
		float r = gold ? 1.0F : 0.48F;
		float g = gold ? 0.84F : 0.85F;
		float b = gold ? 0.42F : 1.0F;

		addBeamQuad(glow, pose, beam.start(), end, side, w * 1.65F, BEAM, r * 0.36F, g * 0.62F, b, 0.52F * alpha);
		addBeamQuad(glow, pose, beam.start(), end, side, w * 0.74F, BEAM, r * 0.78F, g * 0.92F, 1.0F, 0.92F * alpha);
		addBeamQuad(glow, pose, beam.start(), end, side, w * 0.28F, BEAM, 1.0F, 1.0F, 1.0F, alpha);

		// Impact flare at the far end and a smaller flare at the portal mouth.
		addQuad(glow, pose, end, frame.camRight, frame.camUp, 1.55F * w, 1.55F * w, STAR, r, g, b, 0.95F * alpha);
		addQuad(glow, pose, end, frame.camRight, frame.camUp, 3.1F * w, 3.1F * w, GLOW, r * 0.8F, g * 0.9F, 1.0F,
				0.45F * alpha);
		addQuad(glow, pose, beam.start(), frame.camRight, frame.camUp, 0.9F * w, 0.9F * w, GLOW,
				r * 0.8F, g * 0.9F, 1.0F, 0.55F * alpha);
	}

	private static void drawMeteor(VertexConsumer glow, Matrix4f pose, Snapshot frame, MeteorFx meteor, long now,
			double t) {
		if (meteor.impacted || now > meteor.impactMs + 120L || now < meteor.startMs - 50L) {
			return;
		}
		float p = clamp01((now - meteor.startMs) / (float) Math.max(1L, meteor.impactMs - meteor.startMs));
		Vec3 pos = StarfallClientState.meteorPosition(meteor, now);
		Vec3 prev = StarfallClientState.meteorPosition(meteor, now - 80L);
		Vec3 dir = pos.subtract(prev);
		if (dir.lengthSqr() < 1.0E-5) {
			dir = meteor.target.subtract(meteor.start);
		}
		if (dir.lengthSqr() < 1.0E-5) {
			return;
		}
		dir = dir.normalize();
		float len = (6.5F + 10.0F * (float) Math.sqrt(p)) * meteor.size;
		Vec3 tail = pos.subtract(dir.scale(len));
		Vec3 side = sideForSegment(tail, pos, frame.camPos, frame.camRight);
		float r = meteor.golden ? 1.0F : 0.48F;
		float g = meteor.golden ? 0.82F : 0.85F;
		float b = meteor.golden ? 0.40F : 1.0F;

		addBeamQuad(glow, pose, tail, pos, side, 1.65F * meteor.size, BEAM, r * 0.40F, g * 0.65F, b, 0.48F);
		addBeamQuad(glow, pose, tail, pos, side, 0.78F * meteor.size, BEAM, r * 0.85F, g * 0.95F, 1.0F, 0.92F);
		addBeamQuad(glow, pose, pos.subtract(dir.scale(len * 0.72F)), pos, side, 0.30F * meteor.size, BEAM,
				1.0F, 1.0F, 1.0F, 0.98F);

		// Leading star + halo.
		addQuad(glow, pose, pos, frame.camRight, frame.camUp, 1.9F * meteor.size, 1.9F * meteor.size, STAR,
				r, g, b, 0.96F);
		addQuad(glow, pose, pos, frame.camRight, frame.camUp, 4.0F * meteor.size, 4.0F * meteor.size, GLOW,
				r * 0.8F, g * 0.9F, 1.0F, 0.46F);

		// Sparkling debris along the trail.
		for (int k = 1; k <= 3; k++) {
			double along = len * (0.18F * k + 0.12F) + hash01(meteor.seed, k) * 0.6F;
			double wob = (hash01(meteor.seed, k + 10) - 0.5) * 0.9F * meteor.size;
			Vec3 spark = pos.subtract(dir.scale(along)).add(side.scale(wob)).add(0.0, wob * 0.5, 0.0);
			float size = (0.52F - 0.11F * k) * meteor.size;
			addQuad(glow, pose, spark, frame.camRight, frame.camUp, size, size, DUST, r, g, b, 0.84F - 0.14F * k);
		}
	}

	private static void drawImpact(VertexConsumer glow, VertexConsumer dark, Matrix4f pose, Snapshot frame,
			ImpactFx impact, long now, double t) {
		long age = now - impact.startMs();
		long life = impact.durationMs();
		if (age < 0 || age > life) {
			return;
		}
		if (impact.kind() == StarfallClientState.KIND_FINALE) {
			drawFinaleBoom(glow, pose, frame, impact, age, life);
		} else if (impact.kind() == StarfallClientState.KIND_CAST_RING) {
			drawCastRing(glow, pose, frame, impact, age, life);
		} else {
			drawMeteorImpact(glow, pose, frame, impact, age, life, t);
		}
	}

	private static void drawCastRing(VertexConsumer glow, Matrix4f pose, Snapshot frame, ImpactFx impact, long age,
			long life) {
		float p = clamp01(age / (float) life);
		float fade = (1.0F - p) * (1.0F - p);
		float e = easeOutCubic(p);
		Vec3 center = impact.pos();
		float size = impact.size();

		// Expanding circle on the ground.
		float radius = (1.2F + 8.5F * e) * size;
		addQuad(glow, pose, new Vec3(center.x, center.y + 0.14, center.z), new Vec3(1.0, 0.0, 0.0),
				new Vec3(0.0, 0.0, 1.0), radius, radius, RING, 0.42F, 0.82F, 1.0F, 0.85F * fade);

		// Expanding ring around the caster, facing the camera.
		float camRadius = (1.0F + 7.0F * e) * size;
		Vec3 ringCenter = center.add(0.0, 1.4, 0.0);
		addQuad(glow, pose, ringCenter, frame.camRight, frame.camUp, camRadius, camRadius, RING,
				0.46F, 0.84F, 1.0F, 0.75F * fade);
		addQuad(glow, pose, ringCenter, frame.camRight, frame.camUp, camRadius * 1.6F, camRadius * 1.6F, GLOW,
				0.4F, 0.7F, 1.0F, 0.32F * fade);
		addQuad(glow, pose, ringCenter, frame.camRight, frame.camUp, camRadius * 0.55F, camRadius * 0.55F, SWIRL,
				0.5F, 0.86F, 1.0F, 0.55F * fade);
	}

	private static void drawMeteorImpact(VertexConsumer glow, Matrix4f pose, Snapshot frame, ImpactFx impact,
			long age, long life, double t) {
		float p = clamp01(age / (float) life);
		float e = easeOutCubic(clamp01(age / 1050.0F));
		float e2 = easeOutCubic(clamp01((age - 150.0F) / 1050.0F));
		float fade = (float) Math.pow(1.0F - p, 1.6F);
		float fade2 = (float) Math.pow(1.0F - clamp01((age - 150.0F) / 1150.0F), 1.8F);
		boolean golden = impact.kind() == StarfallClientState.KIND_METEOR_GOLD;
		float size = impact.size();
		float r = golden ? 1.0F : 0.46F;
		float g = golden ? 0.82F : 0.82F;
		float b = golden ? 0.38F : 1.0F;
		Vec3 center = impact.pos();
		Vec3 lift = center.add(0.0, 1.1 * size, 0.0);

		// Ground ring.
		float groundRadius = (1.0F + 8.8F * e) * size;
		addQuad(glow, pose, new Vec3(center.x, center.y + 0.12, center.z), new Vec3(1.0, 0.0, 0.0),
				new Vec3(0.0, 0.0, 1.0), groundRadius, groundRadius, RING, r, g, b, 0.88F * fade);

		// Camera-facing shockwaves.
		float ringA = (1.2F + 8.5F * e) * size;
		addQuad(glow, pose, lift, frame.camRight, frame.camUp, ringA, ringA, RING, r, g, b, 0.95F * fade);
		float ringB = (0.6F + 6.4F * e2) * size;
		addQuad(glow, pose, lift, frame.camRight, frame.camUp, ringB, ringB, RING, 0.85F, 0.94F, 1.0F, 0.72F * fade2);

		// Core flash and star flare.
		addQuad(glow, pose, lift, frame.camRight, frame.camUp, (2.6F + 5.0F * e) * size,
				(2.6F + 5.0F * e) * size, GLOW, r * 0.8F, g * 0.9F, 1.0F, 0.82F * fade);
		float starSize = (2.1F + 1.8F * (1.0F - p)) * size;
		addQuad(glow, pose, lift, frame.camRight, frame.camUp, starSize, starSize, STAR, r, g, b, fade);
		addRotatedQuad(glow, pose, lift, cameraBasis(frame), (float) (t * 1.1 + impact.seed() * 0.001F),
				starSize * 1.35F, starSize * 1.35F, DUST, 1.0F, 0.97F, 0.86F, 0.65F * fade);

		// Radial star rays in the camera plane.
		int rays = 8;
		for (int k = 0; k < rays; k++) {
			float angle = (float) (k * FULL_CIRCLE / rays + hash01(impact.seed(), k) * 0.55);
			Vec3 dir = frame.camRight.scale(Math.cos(angle)).add(frame.camUp.scale(Math.sin(angle)));
			Vec3 perp = frame.camUp.scale(Math.cos(angle)).subtract(frame.camRight.scale(Math.sin(angle)));
			float length = (2.4F + 15.0F * e) * size * (0.62F + 0.55F * hash01(impact.seed(), k + 20));
			Vec3 rayCenter = lift.add(dir.scale(length * 0.5F));
			float width = (0.34F + 0.40F * (1.0F - p)) * size * 0.62F;
			addQuad(glow, pose, rayCenter, dir, perp, length * 0.5F, width, DUST, r, g, b, 0.82F * fade);
		}
	}

	private static void drawFinaleBoom(VertexConsumer glow, Matrix4f pose, Snapshot frame, ImpactFx impact, long age,
			long life) {
		float p = clamp01(age / (float) life);
		float fade = (float) Math.pow(1.0F - p, 1.55F);
		float e = easeOutQuint(clamp01(age / 1350.0F));
		float e2 = easeOutQuint(clamp01((age - 160.0F) / 1350.0F));
		float e3 = easeOutQuint(clamp01((age - 340.0F) / 1400.0F));
		Vec3 center = impact.pos();
		Basis cam = cameraBasis(frame);
		Vec3 lift = center.add(0.0, 3.0, 0.0);

		// Ground zero rings racing across the landscape.
		addQuad(glow, pose, new Vec3(center.x, center.y + 0.16, center.z), new Vec3(1.0, 0.0, 0.0),
				new Vec3(0.0, 0.0, 1.0), 8.0F + 74.0F * e, 8.0F + 74.0F * e, RING, 1.0F, 0.86F, 0.55F, 0.95F * fade);
		float r2 = 5.0F + 58.0F * e2;
		addQuad(glow, pose, new Vec3(center.x, center.y + 0.20, center.z), new Vec3(1.0, 0.0, 0.0),
				new Vec3(0.0, 0.0, 1.0), r2, r2, RING, 0.45F, 0.80F, 1.0F, 0.80F * (1.0F - p));

		// Huge camera-facing shockwaves.
		float ringA = 9.0F + 68.0F * e;
		addQuad(glow, pose, lift, cam.right, cam.up, ringA, ringA, RING, 1.0F, 0.88F, 0.58F, 0.95F * fade);
		float ringB = 5.0F + 50.0F * e2;
		float fadeB = (float) Math.pow(1.0F - clamp01((age - 160.0F) / (life - 160.0F)), 1.6F);
		addQuad(glow, pose, lift, cam.right, cam.up, ringB, ringB, RING, 0.45F, 0.82F, 1.0F, 0.85F * fadeB);
		float ringC = 3.0F + 34.0F * e3;
		float fadeC = (float) Math.pow(1.0F - clamp01((age - 340.0F) / (life - 340.0F)), 1.8F);
		addQuad(glow, pose, lift, cam.right, cam.up, ringC, ringC, RING, 0.92F, 0.95F, 1.0F, 0.78F * fadeC);

		// Blinding core.
		float coreSize = 12.0F + 46.0F * e;
		addQuad(glow, pose, lift, cam.right, cam.up, coreSize, coreSize, GLOW, 1.0F, 0.92F, 0.72F, 0.92F * fade);
		addQuad(glow, pose, lift, cam.right, cam.up, coreSize * 0.8F, coreSize * 0.8F, GLOW, 0.50F, 0.78F, 1.0F,
				0.55F * fadeB);
		float starSize = (8.0F + 24.0F * e) * (0.70F + 0.30F * (1.0F - p));
		addQuad(glow, pose, lift, cam.right, cam.up, starSize, starSize, STAR, 1.0F, 0.95F, 0.78F, fade);
		addRotatedQuad(glow, pose, lift, cam, (float) (age * 0.0012), starSize * 1.7F, starSize * 1.7F, SWIRL,
				0.55F, 0.84F, 1.0F, 0.80F * fade);
		addRotatedQuad(glow, pose, lift, cam, (float) (-age * 0.0018), starSize * 2.3F, starSize * 2.3F, IRIS,
				1.0F, 0.82F, 0.45F, 0.70F * fade);

		// The pillar of collapsed starlight reaching into the heavens.
		float pillarHalfWidth = 9.5F * (1.0F - 0.70F * p);
		Vec3 pillarSide = portalBasis(center, frame.camPos).right();
		Vec3 pillarTop = center.add(0.0, 115.0, 0.0);
		addBeamQuad(glow, pose, center, pillarTop, pillarSide, pillarHalfWidth, BEAM, 0.42F, 0.72F, 1.0F, 0.58F * fade);
		addBeamQuad(glow, pose, center, pillarTop, pillarSide, pillarHalfWidth * 0.46F, BEAM, 1.0F, 0.90F, 0.62F,
				0.86F * fade);
		addBeamQuad(glow, pose, center, pillarTop, pillarSide, pillarHalfWidth * 0.18F, BEAM, 1.0F, 1.0F, 1.0F, fade);

		// Star rays sweeping outward in all directions.
		int rays = 20;
		for (int k = 0; k < rays; k++) {
			float angle = (float) (k * FULL_CIRCLE / rays + hash01(impact.seed(), k) * 0.35);
			Vec3 dir = cam.right.scale(Math.cos(angle)).add(cam.up.scale(Math.sin(angle)));
			Vec3 perp = cam.up.scale(Math.cos(angle)).subtract(cam.right.scale(Math.sin(angle)));
			float length = (11.0F + 70.0F * e) * (0.6F + 0.55F * hash01(impact.seed(), k + 40));
			Vec3 rayCenter = lift.add(dir.scale(length * 0.5F));
			float width = 1.05F * (1.0F - 0.55F * p) * (0.7F + 0.5F * hash01(impact.seed(), k + 70));
			boolean gold = (k % 3) == 0;
			addQuad(glow, pose, rayCenter, dir, perp, length * 0.5F, width, DUST,
					gold ? 1.0F : 0.52F, gold ? 0.84F : 0.84F, gold ? 0.42F : 1.0F, 0.88F * fade);
		}

		// Scattering starlight shards.
		for (int k = 0; k < 18; k++) {
			float angle = (float) (k * GOLDEN_RATIO_ANGLE + impact.seed() * 0.01F);
			float radius = (5.0F + 64.0F * e) * (0.35F + 0.65F * hash01(impact.seed(), k + 100));
			Vec3 dir = cam.right.scale(Math.cos(angle)).add(cam.up.scale(Math.sin(angle)));
			Vec3 pos = lift.add(dir.scale(radius));
			float size = (1.1F + 1.5F * hash01(impact.seed(), k + 130)) * (1.0F - 0.5F * p);
			boolean gold = (k % 2) == 0;
			addRotatedQuad(glow, pose, pos, cam, (float) (age * 0.001F + k), size, size, DUST,
					gold ? 1.0F : 0.55F, gold ? 0.84F : 0.86F, gold ? 0.42F : 1.0F, 0.78F * fade);
		}
	}

	// ------------------------------------------------------------------ 1500 x 1500 annihilation

	/** Colossal ongoing shockwave while the 1500 x 1500 burst spreads: giant rings, a sky-high
	 *  pillar of starlight, a slowly turning vortex above the crater and long radial rays. */
	private static void drawMegaAnnihilation(VertexConsumer glow, Matrix4f pose, Snapshot frame, long now, double t) {
		Vec3 center = frame.megaCenter;
		boolean active = frame.megaActive && now - StarfallClientState.megaLastPulseMs() < 4000L;
		float fade = active ? 1.0F : 1.0F - clamp01(frame.megaDoneMs > 0L ? (now - frame.megaDoneMs) / 2600.0F : 1.0F);
		if (fade <= 0.01F) {
			return;
		}
		float progress = clamp01(frame.megaProgress);
		float e = easeOutCubic(progress);
		Basis cam = cameraBasis(frame);
		Vec3 lift = center.add(0.0, 34.0, 0.0);
		float pulse = 0.86F + 0.14F * (float) Math.sin(t * 5.2);

		// Two colossal camera-facing shockwave rings racing outward across the 1500-block zone.
		float ringA = 26.0F + 710.0F * e;
		addQuad(glow, pose, lift, cam.right, cam.up, ringA, ringA, RING, 1.0F, 0.80F, 0.44F, 0.62F * fade * pulse);
		float ringB = 14.0F + 585.0F * easeOutCubic(clamp01(progress * 0.96F + 0.02F));
		addQuad(glow, pose, lift, cam.right, cam.up, ringB, ringB, RING, 0.46F, 0.78F, 1.0F, 0.58F * fade);
		float ringC = 8.0F + 410.0F * easeOutCubic(clamp01(progress * 0.94F));
		addQuad(glow, pose, lift, cam.right, cam.up, ringC, ringC, RING, 0.92F, 0.92F, 1.0F, 0.42F * fade);

		// The pillar of annihilation climbing hundreds of blocks into the sky.
		float pillarHalf = 15.0F + 12.0F * (1.0F - e);
		Vec3 side = portalBasis(center, frame.camPos).right();
		Vec3 top = center.add(0.0, 470.0, 0.0);
		addBeamQuad(glow, pose, center, top, side, pillarHalf, BEAM, 0.40F, 0.72F, 1.0F, 0.52F * fade);
		addBeamQuad(glow, pose, center, top, side, pillarHalf * 0.46F, BEAM, 1.0F, 0.88F, 0.58F, 0.80F * fade);
		addBeamQuad(glow, pose, center, top, side, pillarHalf * 0.16F, BEAM, 1.0F, 1.0F, 1.0F, 0.92F * fade);

		// A slowly turning vortex and glowing core hanging over the crater.
		Vec3 skyFocus = center.add(0.0, 175.0, 0.0);
		float vortex = 105.0F + 75.0F * e;
		addRotatedQuad(glow, pose, skyFocus, cam, (float) (t * 0.16), vortex, vortex, SWIRL, 0.44F, 0.70F, 1.0F, 0.50F * fade);
		addRotatedQuad(glow, pose, skyFocus, cam, (float) (-t * 0.11 + 0.7), vortex * 1.45F, vortex * 1.45F, IRIS, 1.0F, 0.80F, 0.42F, 0.30F * fade);
		Vec3 corePos = center.add(0.0, 6.0, 0.0);
		float core = 34.0F + 32.0F * e;
		addQuad(glow, pose, corePos, cam.right, cam.up, core, core, GLOW, 1.0F, 0.92F, 0.72F, 0.72F * fade * pulse);
		addQuad(glow, pose, corePos, cam.right, cam.up, core * 0.7F, core * 0.7F, GLOW, 0.46F, 0.76F, 1.0F, 0.50F * fade);

		// Long star rays stabbing out of the crater.
		int rays = 16;
		for (int k = 0; k < rays; k++) {
			float angle = (float) (k * FULL_CIRCLE / rays + hash01(424242L, k) * 0.35 + t * 0.04);
			Vec3 dir = cam.right.scale(Math.cos(angle)).add(cam.up.scale(Math.sin(angle)));
			Vec3 perp = cam.up.scale(Math.cos(angle)).subtract(cam.right.scale(Math.sin(angle)));
			float length = (170.0F + 360.0F * e) * (0.5F + 0.5F * hash01(424242L, k + 31));
			Vec3 rayCenter = lift.add(dir.scale(length * 0.5F));
			float width = 2.6F * (1.0F - 0.45F * progress) * (0.6F + 0.6F * hash01(424242L, k + 57));
			boolean gold = (k % 3) == 0;
			addQuad(glow, pose, rayCenter, dir, perp, length * 0.5F, width, DUST,
					gold ? 1.0F : 0.50F, gold ? 0.82F : 0.82F, gold ? 0.42F : 1.0F, 0.52F * fade);
		}
	}
}
