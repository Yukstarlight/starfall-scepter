package com.starfall.client;

import com.starfall.effect.PortalLayout;
import com.starfall.effect.PortalLayout.PortalDef;
import com.starfall.net.StarfallNetworking;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Client-side timeline and particle director. Everything here runs on the client thread; the world
 * renderer takes an immutable snapshot during frame extraction so drawing can happen safely later.
 */
public final class StarfallClientState {
	public static final int STAGE_IDLE = 0;
	public static final int STAGE_ABYSS = 1;
	public static final int STAGE_SKY = 2;
	public static final int STAGE_FINALE = 3;

	public static final int KIND_FINALE = 0;
	public static final int KIND_METEOR_BLUE = 1;
	public static final int KIND_CAST_RING = 2;
	public static final int KIND_METEOR_GOLD = 4;

	private static final double FULL_CIRCLE = Math.PI * 2.0;
	private static final Random RNG = new Random();

	private static int stage = STAGE_IDLE;
	private static int casterId = -1;
	private static Vec3 anchor = Vec3.ZERO;
	private static float castYaw;
	private static long stageStartMs;
	private static long stageEndMs;
	private static long finaleStartMs;
	private static boolean finaleBoomTriggered;

	private static final List<BeamFx> BEAMS = new ArrayList<>();
	private static final List<MeteorFx> METEORS = new ArrayList<>();
	private static final List<ImpactFx> IMPACTS = new ArrayList<>();
	private static Banner banner;

	private static long flashStartMs;
	private static long flashDurationMs;
	private static int flashColor;

	private static long glitchStartMs;
	private static long glitchEndMs;

	private static long shakeStartMs;
	private static long shakeEndMs;
	private static float shakeStrength;

	private static Vec3 megaCenter = Vec3.ZERO;
	private static float megaProgress;
	private static boolean megaActive;
	private static long megaLastPulseMs;
	private static long megaDoneMs;

	public record BeamFx(long startMs, int durationMs, Vec3 start, Vec3 end, int variant, float width, long seed) {
	}

	public static final class MeteorFx {
		public final Vec3 start;
		public final Vec3 target;
		public final long startMs;
		public final long impactMs;
		public final float size;
		public final boolean golden;
		public final long seed;
		public boolean impacted;

		MeteorFx(Vec3 start, Vec3 target, long startMs, long impactMs, float size, boolean golden, long seed) {
			this.start = start;
			this.target = target;
			this.startMs = startMs;
			this.impactMs = impactMs;
			this.size = size;
			this.golden = golden;
			this.seed = seed;
		}
	}

	public record ImpactFx(Vec3 pos, long startMs, int kind, float size, long seed) {
		public long durationMs() {
			return switch (kind) {
				case KIND_FINALE -> 3600L;
				case KIND_CAST_RING -> 1300L;
				default -> 1600L;
			};
		}
	}

	public record Banner(Component title, Component subtitle, int accent, long startMs, long durationMs) {
	}

	private StarfallClientState() {
	}

	// ------------------------------------------------------------------ accessors for renderer/HUD

	public static int stage() {
		return stage;
	}

	public static Vec3 anchor() {
		return anchor;
	}

	/** Entity id of the current caster, or -1 if none; used by the renderer for per-frame interpolation. */
	public static int casterId() {
		return casterId;
	}

	public static float castYaw() {
		return castYaw;
	}

	public static long stageStartMs() {
		return stageStartMs;
	}

	public static long stageEndMs() {
		return stageEndMs;
	}

	public static long finaleStartMs() {
		return finaleStartMs;
	}

	public static boolean finaleBoomTriggered() {
		return finaleBoomTriggered;
	}

	public static List<BeamFx> beams() {
		return BEAMS;
	}

	public static List<MeteorFx> meteors() {
		return METEORS;
	}

	public static List<ImpactFx> impacts() {
		return IMPACTS;
	}

	public static Banner currentBanner(long now) {
		if (banner == null) {
			return null;
		}
		if (now > banner.startMs() + banner.durationMs()) {
			return null;
		}
		return banner;
	}

	public static int flashColor(long now) {
		if (flashDurationMs <= 0 || now < flashStartMs || now > flashStartMs + flashDurationMs) {
			return 0;
		}
		float p = (now - flashStartMs) / (float) flashDurationMs;
		int baseAlpha = (flashColor >>> 24) & 0xFF;
		int alpha = (int) (baseAlpha * Math.pow(1.0F - p, 1.7F));
		return (alpha << 24) | (flashColor & 0x00FFFFFF);
	}

	public static float shakeAmplitude(long now) {
		if (shakeStrength <= 0.0F || now >= shakeEndMs || now < shakeStartMs) {
			return 0.0F;
		}
		float p = (now - shakeStartMs) / (float) Math.max(1L, shakeEndMs - shakeStartMs);
		return shakeStrength * (1.0F - p) * (1.0F - p);
	}

	public static float vignetteAlpha(long now) {
		float base = switch (stage) {
			case STAGE_ABYSS -> 0.46F + 0.06F * (float) Math.sin(now * 0.0035);
			case STAGE_SKY -> 0.54F + 0.07F * (float) Math.sin(now * 0.0042);
			case STAGE_FINALE -> finaleBoomTriggered ? 0.0F : Math.min(1.0F, 0.55F + (now - finaleStartMs) / 2300.0F * 0.45F);
			default -> 0.0F;
		};
		if ((stage == STAGE_ABYSS || stage == STAGE_SKY) && stageEndMs > 0L && now > stageEndMs - 1200L) {
			base *= Math.max(0.0F, (stageEndMs - now) / 1200.0F);
		}
		return Math.max(0.0F, base);
	}

	public static boolean glitchActive(long now) {
		return glitchEndMs > glitchStartMs && now >= glitchStartMs && now < glitchEndMs;
	}

	public static boolean megaActive() {
		return megaActive;
	}

	public static float megaProgress() {
		return megaProgress;
	}

	public static Vec3 megaCenter() {
		return megaCenter;
	}

	public static long megaLastPulseMs() {
		return megaLastPulseMs;
	}

	public static long megaDoneMs() {
		return megaDoneMs;
	}

	public static boolean megaVisible(long now) {
		if (megaActive && now - megaLastPulseMs < 4000L) {
			return true;
		}
		return !megaActive && megaDoneMs > 0L && now - megaDoneMs < 2600L;
	}

	public static long glitchStartMs() {
		return glitchStartMs;
	}

	// ------------------------------------------------------------------ network events (client thread)

	public static void onCast(StarfallNetworking.CastPayload payload) {
		long now = Util.getMillis();
		int newStage = payload.stage();

		if (newStage == STAGE_IDLE) {
			if (casterId == payload.casterId() || payload.casterId() == -1) {
				stage = STAGE_IDLE;
				finaleBoomTriggered = false;
				glitchEndMs = 0L;
				METEORS.clear();
				BEAMS.clear();
				if (payload.casterId() == -1) {
					IMPACTS.clear();
				}
			}
			return;
		}

		boolean continuing = casterId == payload.casterId() && newStage > stage && stage >= STAGE_ABYSS;
		if (!continuing && newStage != STAGE_ABYSS) {
			// Joined mid-combo (or a packet was skipped): show the earlier phase as already open.
			stageStartMs = now - 1200L;
		}

		casterId = payload.casterId();
		anchor = new Vec3(payload.x(), payload.y(), payload.z());
		castYaw = payload.yaw();
		stage = newStage;
		// durationTicks < 0 means the stage lasts forever (until dismissed or advanced).
		stageEndMs = payload.durationTicks() < 0 ? -1L : now + payload.durationTicks() * 50L;

		if (newStage == STAGE_ABYSS) {
			stageStartMs = now;
			finaleBoomTriggered = false;
			glitchEndMs = 0L;
			METEORS.clear();
			BEAMS.clear();
			IMPACTS.add(new ImpactFx(anchor, now, KIND_CAST_RING, 1.5F, 1101));
			showBanner("banner.starfall.starfall.title", "banner.starfall.starfall.sub", 0xFF66D9FF, 2800L, now);
			triggerFlash(now, 320L, 0x553070FF);
			triggerShake(now, 550L, 0.55F);
		} else if (newStage == STAGE_SKY) {
			glitchEndMs = 0L;
			if (!continuing && stageStartMs == 0L) {
				stageStartMs = now - 1200L;
			}
			METEORS.clear();
			IMPACTS.add(new ImpactFx(anchor, now, KIND_CAST_RING, 2.2F, 2202));
			showBanner("banner.starfall.starry.title", "banner.starfall.starry.sub", 0xFFFFD67A, 3400L, now);
			triggerFlash(now, 550L, 0x66FFD27A);
			triggerShake(now, 800L, 0.9F);
		} else if (newStage == STAGE_FINALE) {
			stageStartMs = now;
			finaleStartMs = now;
			finaleBoomTriggered = false;
			// HORROR 422/404 screen corruption: exactly two seconds, then it snaps away.
			glitchStartMs = now;
			glitchEndMs = now + 2000L;
			METEORS.clear();
			BEAMS.clear();
			showBanner("banner.starfall.finale.title", "banner.starfall.finale.sub", 0xFFD9C2FF, 3600L, now);
			triggerFlash(now, 320L, 0x4A6A2CE0);
			triggerShake(now, 1000L, 1.0F);
		}
	}

	public static void onBeam(StarfallNetworking.BeamPayload payload) {
		long now = Util.getMillis();
		Vec3 start = new Vec3(payload.sx(), payload.sy(), payload.sz());
		Vec3 end = new Vec3(payload.ex(), payload.ey(), payload.ez());
		BEAMS.add(new BeamFx(now, Math.max(2, payload.lifeTicks()) * 50, start, end, payload.variant(), 1.0F,
				RNG.nextLong()));
		while (BEAMS.size() > 80) {
			BEAMS.remove(0);
		}
	}

	public static void onMeteor(StarfallNetworking.MeteorPayload payload) {
		long now = Util.getMillis();
		Vec3 target = new Vec3(payload.x(), payload.y(), payload.z());
		Random random = new Random(payload.seed() * 31L + 17L);
		double dx = (random.nextDouble() - 0.5) * 18.0;
		double dz = (random.nextDouble() - 0.5) * 18.0;
		double dy = 50.0 + random.nextDouble() * 14.0;
		Vec3 start = target.add(dx, dy, dz);
		long impactMs = now + Math.max(1, payload.delayTicks()) * 50L;
		METEORS.add(new MeteorFx(start, target, now, impactMs, payload.size(), payload.golden(), payload.seed()));
		while (METEORS.size() > 32) {
			METEORS.remove(0);
		}
	}

	public static void onImpact(StarfallNetworking.ImpactPayload payload) {
		long now = Util.getMillis();
		Vec3 pos = new Vec3(payload.x(), payload.y(), payload.z());
		if (payload.kind() == KIND_FINALE) {
			if (!finaleBoomTriggered) {
				triggerFinaleBoom(pos, now);
			}
		} else {
			int kind = payload.seed() % 2 == 0 ? KIND_METEOR_GOLD : KIND_METEOR_BLUE;
			IMPACTS.add(new ImpactFx(pos, now, kind, payload.size(), payload.seed()));
			triggerFlash(now, 260L, 0x38FFE2A0);
			triggerShake(now, 450L, 0.65F);
		}
	}

	public static void onMega(StarfallNetworking.MegaPayload payload) {
		long now = Util.getMillis();
		Vec3 center = new Vec3(payload.x(), payload.y(), payload.z());
		megaCenter = center;
		megaProgress = Math.max(0.0F, Math.min(1.0F, payload.progress()));
		megaActive = payload.active();
		megaLastPulseMs = now;
		Minecraft client = Minecraft.getInstance();
		if (payload.active()) {
			if (client.player != null) {
				double d2 = client.player.position().distanceToSqr(center);
				float strength = d2 < 220.0 * 220.0 ? 1.35F : (d2 < 620.0 * 620.0 ? 0.55F : 0.22F);
				triggerShake(now, 700L, strength);
			}
		} else {
			megaDoneMs = now;
			triggerFlash(now, 520L, 0x30FFE7BC);
		}
	}

	private static void triggerFinaleBoom(Vec3 pos, long now) {
		finaleBoomTriggered = true;
		IMPACTS.add(new ImpactFx(pos, now, KIND_FINALE, 1.0F, 424242L));
		triggerFlash(now, 1100L, 0xE8FFF2CF);
		triggerShake(now, 1900L, 2.6F);
		Minecraft client = Minecraft.getInstance();
		if (client.level != null) {
			spawnFinaleParticles(client.level, pos);
		}
	}

	// ------------------------------------------------------------------ per-tick update

	public static void clientTick(Minecraft client) {
		long now = Util.getMillis();
		if (client.level == null) {
			resetAll();
			return;
		}

		if ((stage == STAGE_ABYSS || stage == STAGE_SKY) && stageEndMs > 0L && now > stageEndMs + 1600L) {
			stage = STAGE_IDLE;
		}
		if (stage == STAGE_FINALE && now > stageEndMs + 1600L) {
			stage = STAGE_IDLE;
			finaleBoomTriggered = false;
		}
		if (stage == STAGE_FINALE && !finaleBoomTriggered && now - finaleStartMs >= 2250L + 900L) {
			// Safety net: if the detonation packet is late, still show the finale.
			triggerFinaleBoom(anchor, now);
		}
		if (megaActive && now - megaLastPulseMs > 5000L) {
			megaActive = false;
			megaDoneMs = now;
		}
		// The abyssal throne (stages 1 and 2) follows its caster around the world.
		if ((stage == STAGE_ABYSS || stage == STAGE_SKY) && casterId >= 0) {
			Entity caster = client.level.getEntity(casterId);
			if (caster != null) {
				anchor = new Vec3(caster.getX(), caster.getY(), caster.getZ());
				castYaw = caster.getYRot();
			}
		}

		BEAMS.removeIf(b -> now > b.startMs() + b.durationMs() + 60L);
		IMPACTS.removeIf(i -> now > i.startMs() + i.durationMs() + 60L);

		Iterator<MeteorFx> iterator = METEORS.iterator();
		while (iterator.hasNext()) {
			MeteorFx meteor = iterator.next();
			if (!meteor.impacted && now >= meteor.impactMs) {
				meteor.impacted = true;
				IMPACTS.add(new ImpactFx(meteor.target, meteor.impactMs,
						meteor.golden ? KIND_METEOR_GOLD : KIND_METEOR_BLUE, meteor.size, meteor.seed));
				spawnMeteorImpact(client.level, meteor);
				triggerFlash(meteor.impactMs, 240L, meteor.golden ? 0x40FFD57A : 0x404D9CFF);
				triggerShake(meteor.impactMs, 420L, 0.45F * meteor.size);
			}
			if (meteor.impacted && now > meteor.impactMs + 700L) {
				iterator.remove();
			}
		}

		if (client.player == null) {
			return;
		}
		if (megaActive && now - megaLastPulseMs < 1500L) {
			// Ambient ash and rising embers while the crater keeps spreading; runs even after the cast ends.
			if (client.player.position().distanceToSqr(megaCenter) < 900.0 * 900.0) {
				spawnMegaAmbient(client.level, now);
			}
		}
		if (stage == STAGE_IDLE) {
			return;
		}
		if (anchor.distanceToSqr(client.player.position()) > 110.0 * 110.0) {
			return;
		}

		if (stage == STAGE_ABYSS || stage == STAGE_SKY) {
			spawnPortalAmbient(client.level, now);
		} else if (stage == STAGE_FINALE && !finaleBoomTriggered) {
			spawnFinaleChargeAmbient(client.level, now);
		}

		for (MeteorFx meteor : METEORS) {
			if (meteor.impacted) {
				continue;
			}
			Vec3 pos = meteorPosition(meteor, now);
			for (int k = 0; k < 2; k++) {
				double ox = (RNG.nextDouble() - 0.5) * 0.8 * meteor.size;
				double oy = (RNG.nextDouble() - 0.5) * 0.8 * meteor.size;
				double oz = (RNG.nextDouble() - 0.5) * 0.8 * meteor.size;
				if (meteor.golden && RNG.nextBoolean()) {
					client.level.addParticle(ParticleTypes.FIREWORK, pos.x + ox, pos.y + oy, pos.z + oz,
							0.0, -0.08, 0.0);
				} else if (RNG.nextBoolean()) {
					client.level.addParticle(ParticleTypes.END_ROD, pos.x + ox, pos.y + oy, pos.z + oz,
							0.0, -0.06, 0.0);
				} else {
					client.level.addParticle(ParticleTypes.SOUL_FIRE_FLAME, pos.x + ox, pos.y + oy, pos.z + oz,
							0.0, -0.05, 0.0);
				}
			}
		}
	}

	private static void resetAll() {
		stage = STAGE_IDLE;
		casterId = -1;
		finaleBoomTriggered = false;
		BEAMS.clear();
		METEORS.clear();
		IMPACTS.clear();
		banner = null;
		flashDurationMs = 0;
		shakeStrength = 0.0F;
		glitchEndMs = 0L;
		megaActive = false;
		megaProgress = 0.0F;
		megaLastPulseMs = 0L;
		megaDoneMs = 0L;
	}

	// ------------------------------------------------------------------ geometry helpers shared with renderer

	public static Vec3 meteorPosition(MeteorFx meteor, long now) {
		float p = Math.max(0.0F, Math.min(1.0F, (now - meteor.startMs) / (float) Math.max(1L, meteor.impactMs - meteor.startMs)));
		double q = Math.pow(p, 1.55);
		Vec3 linear = meteor.start.lerp(meteor.target, q);
		double arc = Math.sin(Math.PI * p) * (1.0 - p) * 3.0;
		return linear.add(0.0, arc, 0.0);
	}

	// ------------------------------------------------------------------ ambient particle directors

	private static void spawnPortalAmbient(ClientLevel level, long now) {
		Vec3 eye = Minecraft.getInstance().player.getEyePosition();
		double elapsed = Math.max(0.0, now - stageStartMs);
		int spawned = 0;

		for (int attempt = 0; attempt < 14 && spawned < 15; attempt++) {
			int index = RNG.nextInt(PortalLayout.PORTALS.size());
			PortalDef def = PortalLayout.PORTALS.get(index);
			double open = Math.min(1.0, Math.max(0.0, (elapsed - index * 45.0) / 680.0));
			if (open < 0.35) {
				continue;
			}
			Vec3 center = PortalLayout.center(anchor, castYaw, def);
			if (center.distanceToSqr(eye) > 52.0 * 52.0) {
				continue;
			}
			Vec3 toCam = eye.subtract(center);
			toCam = new Vec3(toCam.x, 0.0, toCam.z);
			if (toCam.lengthSqr() < 1.0E-4) {
				continue;
			}
			toCam = toCam.normalize();
			Vec3 planeRight = new Vec3(toCam.z, 0.0, -toCam.x);
			double ang = RNG.nextDouble() * FULL_CIRCLE;
			double radX = def.width() * 0.5 * open;
			double radY = def.width() * 0.5 * def.heightRatio() * open;
			double ox = Math.cos(ang) * radX;
			double oy = Math.sin(ang) * radY;
			Vec3 pos = center.add(planeRight.scale(ox)).add(0.0, oy, 0.0);
			Vec3 tangent = planeRight.scale(-Math.sin(ang) * 0.12).add(0.0, Math.cos(ang) * 0.12, 0.0);

			int kind = RNG.nextInt(10);
			if (kind < 4) {
				level.addParticle(ParticleTypes.SOUL_FIRE_FLAME, pos.x, pos.y, pos.z,
						tangent.x * 0.45, 0.015 + tangent.y * 0.2, tangent.z * 0.45);
			} else if (kind < 7) {
				level.addParticle(ParticleTypes.END_ROD, pos.x, pos.y, pos.z,
						tangent.x * 0.7, 0.012, tangent.z * 0.7);
			} else if (kind < 9) {
				level.addParticle(ParticleTypes.SCULK_SOUL, pos.x, pos.y, pos.z,
						tangent.x * 0.35, 0.02, tangent.z * 0.35);
			} else {
				level.addParticle(ParticleTypes.ELECTRIC_SPARK, pos.x, pos.y, pos.z,
						tangent.x * 1.2, tangent.y * 1.2, tangent.z * 1.2);
			}
			spawned++;
		}

		// Arcane circle motes under the caster.
		for (int k = 0; k < 2; k++) {
			double a = RNG.nextDouble() * FULL_CIRCLE;
			double r = 2.6 + RNG.nextDouble() * 3.4;
			level.addParticle(ParticleTypes.ENCHANT, anchor.x + Math.cos(a) * r, anchor.y + 0.25 + RNG.nextDouble() * 0.5,
					anchor.z + Math.sin(a) * r, -Math.sin(a) * 0.35, 0.22, Math.cos(a) * 0.35);
		}

		if (stage == STAGE_SKY) {
			// Golden stardust drifting around the caster during the Starry Night.
			for (int k = 0; k < 3; k++) {
				double a = RNG.nextDouble() * FULL_CIRCLE;
				double r = 5.0 + RNG.nextDouble() * 8.0;
				double y = 1.5 + RNG.nextDouble() * 7.0;
				level.addParticle(RNG.nextInt(3) == 0 ? ParticleTypes.FIREWORK : ParticleTypes.END_ROD,
						anchor.x + Math.cos(a) * r, anchor.y + y, anchor.z + Math.sin(a) * r,
						-Math.sin(a) * 0.08, 0.03, Math.cos(a) * 0.08);
			}
		}
	}

	private static void spawnFinaleChargeAmbient(ClientLevel level, long now) {
		double t = Math.max(0.0, Math.min(2.25, (now - finaleStartMs) / 1000.0));
		float charge = (float) (t / 2.25);
		float yawRad = (float) Math.toRadians(castYaw);
		Vec3 behind = new Vec3(Math.sin(yawRad), 0.0, -Math.cos(yawRad));
		Vec3 focus = anchor.add(behind.scale(3.2)).add(0.0, 2.5, 0.0);

		int count = 8 + (int) (charge * 20.0F);
		for (int i = 0; i < count; i++) {
			double a = RNG.nextDouble() * FULL_CIRCLE;
			double r = (1.0 - charge * 0.55) * (6.0 + RNG.nextDouble() * 9.0);
			double x = focus.x + Math.cos(a) * r;
			double y = focus.y + (RNG.nextDouble() - 0.3) * 8.0 * (1.0 - charge * 0.6);
			double z = focus.z + Math.sin(a) * r;
			double vx = (focus.x - x) * 0.10;
			double vy = (focus.y - y) * 0.10;
			double vz = (focus.z - z) * 0.10;
			level.addParticle(RNG.nextInt(3) == 0 ? ParticleTypes.END_ROD : ParticleTypes.SOUL_FIRE_FLAME,
					x, y, z, vx, vy, vz);
		}
		// Streaks falling inward near the singularity.
		for (int i = 0; i < 6; i++) {
			double a = RNG.nextDouble() * FULL_CIRCLE;
			double r = 2.0 + RNG.nextDouble() * 4.0;
			level.addParticle(ParticleTypes.ELECTRIC_SPARK, focus.x + Math.cos(a) * r, focus.y + (RNG.nextDouble() - 0.5) * 4.0,
					focus.z + Math.sin(a) * r, -Math.cos(a) * 0.5, 0.0, -Math.sin(a) * 0.5);
		}
	}

	private static void spawnMeteorImpact(ClientLevel level, MeteorFx meteor) {
		Vec3 pos = meteor.target;
		int count = (int) (22 + 24 * meteor.size);
		for (int i = 0; i < count; i++) {
			double a = RNG.nextDouble() * FULL_CIRCLE;
			double r = Math.sqrt(RNG.nextDouble()) * 3.4 * meteor.size;
			double dx = Math.cos(a);
			double dz = Math.sin(a);
			double px = pos.x + dx * r;
			double pz = pos.z + dz * r;
			double py = pos.y + 0.3 + RNG.nextDouble() * 2.2 * meteor.size;
			double vx = dx * (0.15 + RNG.nextDouble() * 0.35);
			double vz = dz * (0.15 + RNG.nextDouble() * 0.35);
			double vy = 0.12 + RNG.nextDouble() * 0.45;
			int pick = RNG.nextInt(6);
			if (meteor.golden && pick < 2) {
				level.addParticle(ParticleTypes.FIREWORK, px, py, pz, vx, vy, vz);
			} else if (pick < 4) {
				level.addParticle(ParticleTypes.END_ROD, px, py, pz, vx * 0.8, vy, vz * 0.8);
			} else if (pick < 5) {
				level.addParticle(ParticleTypes.SOUL_FIRE_FLAME, px, py, pz, vx, vy * 0.6, vz);
			} else {
				level.addParticle(ParticleTypes.ELECTRIC_SPARK, px, py, pz, vx * 1.6, vy, vz * 1.6);
			}
		}
		level.addParticle(meteor.size > 1.2F ? ParticleTypes.EXPLOSION_EMITTER : ParticleTypes.EXPLOSION,
				pos.x, pos.y + 0.5, pos.z, 0.0, 0.0, 0.0);
	}

	private static void spawnFinaleParticles(ClientLevel level, Vec3 pos) {
		for (int i = 0; i < 260; i++) {
			double a = RNG.nextDouble() * FULL_CIRCLE;
			double r = Math.sqrt(RNG.nextDouble()) * 11.0;
			double px = pos.x + Math.cos(a) * r;
			double pz = pos.z + Math.sin(a) * r;
			double py = pos.y + 0.5 + RNG.nextDouble() * 8.0;
			double vx = Math.cos(a) * (0.25 + RNG.nextDouble() * 0.7);
			double vz = Math.sin(a) * (0.25 + RNG.nextDouble() * 0.7);
			double vy = 0.2 + RNG.nextDouble() * 0.8;
			int pick = RNG.nextInt(5);
			if (pick == 0) {
				level.addParticle(ParticleTypes.FIREWORK, px, py, pz, vx, vy, vz);
			} else if (pick <= 2) {
				level.addParticle(ParticleTypes.END_ROD, px, py, pz, vx, vy, vz);
			} else if (pick == 3) {
				level.addParticle(ParticleTypes.SOUL_FIRE_FLAME, px, py, pz, vx, vy * 0.6, vz);
			} else {
				level.addParticle(ParticleTypes.ELECTRIC_SPARK, px, py, pz, vx * 1.5, vy, vz * 1.5);
			}
		}
		// Vertical pillar of starlight.
		for (int i = 0; i < 90; i++) {
			double a = RNG.nextDouble() * FULL_CIRCLE;
			double r = RNG.nextDouble() * 2.6;
			double y = pos.y + RNG.nextDouble() * 28.0;
			level.addParticle(RNG.nextBoolean() ? ParticleTypes.END_ROD : ParticleTypes.SOUL_FIRE_FLAME,
					pos.x + Math.cos(a) * r, y, pos.z + Math.sin(a) * r,
					-Math.cos(a) * 0.1, 0.25 + RNG.nextDouble() * 0.35, -Math.sin(a) * 0.1);
		}
		for (int k = 0; k < 5; k++) {
			double a = k * FULL_CIRCLE / 5.0;
			double r = 7.0 + RNG.nextDouble() * 7.0;
			level.addParticle(ParticleTypes.EXPLOSION_EMITTER, pos.x + Math.cos(a) * r, pos.y + 1.5 + RNG.nextDouble() * 2.5,
					pos.z + Math.sin(a) * r, 0.0, 0.0, 0.0);
		}
	}

	private static void spawnMegaAmbient(ClientLevel level, long now) {
		Minecraft client = Minecraft.getInstance();
		if (client.player == null) {
			return;
		}
		Vec3 p = client.player.position();
		for (int i = 0; i < 4; i++) {
			double x = p.x + (RNG.nextDouble() - 0.5) * 44.0;
			double z = p.z + (RNG.nextDouble() - 0.5) * 44.0;
			double y = p.y - 10.0 + RNG.nextDouble() * 22.0;
			int pick = RNG.nextInt(5);
			if (pick < 2) {
				level.addParticle(ParticleTypes.ASH, x, y, z, (RNG.nextDouble() - 0.5) * 0.2, 0.05 + RNG.nextDouble() * 0.1, (RNG.nextDouble() - 0.5) * 0.2);
			} else if (pick < 4) {
				level.addParticle(ParticleTypes.SOUL_FIRE_FLAME, x, y, z, (RNG.nextDouble() - 0.5) * 0.4, 0.18 + RNG.nextDouble() * 0.35, (RNG.nextDouble() - 0.5) * 0.4);
			} else {
				level.addParticle(ParticleTypes.SMOKE, x, y, z, 0.0, 0.08, 0.0);
			}
		}
	}

	// ------------------------------------------------------------------ HUD/effect triggers

	private static void showBanner(String titleKey, String subtitleKey, int accent, long durationMs, long now) {
		banner = new Banner(Component.translatable(titleKey), Component.translatable(subtitleKey), accent, now, durationMs);
	}

	private static void triggerFlash(long now, long durationMs, int color) {
		flashStartMs = now;
		flashDurationMs = durationMs;
		flashColor = color;
	}

	private static void triggerShake(long now, long durationMs, float strength) {
		shakeStartMs = now;
		shakeEndMs = now + durationMs;
		shakeStrength = Math.max(strength, shakeAmplitude(now));
	}
}
