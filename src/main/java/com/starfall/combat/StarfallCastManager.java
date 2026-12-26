package com.starfall.combat;

import com.starfall.Starfall;
import com.starfall.effect.PortalLayout;
import com.starfall.effect.PortalLayout.PortalDef;
import com.starfall.net.StarfallNetworking;
import com.starfall.registry.ModComponents;
import com.starfall.registry.ModItems;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Server-side brain of the Scepter of Starfall.
 *
 * <p>Combo (right-click in sequence):
 * <ol>
 *   <li><b>星临 / Starfall</b> — thirteen abyssal eyes open behind the caster. An opening volley
 *       impales up to twelve enemies, then the eyes fire synchronized lances once per second for 12s.</li>
 *   <li><b>星陨 / Starry Night</b> — the world is painted as Van Gogh's Starry Night for nearby players
 *       and a 24-meteor storm rains down around the caster over roughly 26 seconds.</li>
 *   <li><b>星海归寂 / Silent Galaxy</b> — all portals collapse into a singularity; two seconds later
 *       it detonates for 1500 damage and annihilates a 1500 x 1500 block zone (bedrock included),
 *       then everything returns to normal.</li>
 * </ol>
 */
public final class StarfallCastManager {
	public static final int STAGE_DURATION_ABYSS = 600;   // 30s
	public static final int STAGE_DURATION_SKY = 1200;    // 60s
	public static final int FINALE_DURATION = 70;         // 3.5s
	public static final int FINALE_BOOM_TICK = 45;        // 2.25s
	public static final int METEOR_LEAD_TICKS = 20;       // 1s fall time
	private static final double SKY_EFFECT_RADIUS = 192.0;
	private static final double FX_BROADCAST_RADIUS = 256.0;
	/** Radius around the caster that crater/meteor carving never touches (keeps their footing intact). */
	private static final double CASTER_SAFE_RADIUS = 5.0;

	private static final Map<UUID, ActiveCast> ACTIVE = new HashMap<>();
	private static final List<ScheduledEvent> EVENTS = new ArrayList<>();
	private static final RandomSource RANDOM = RandomSource.create();
	private static long serverTick;
	private static int nextGeneration = 1;

	private record ActiveCast(UUID playerId, int stage, long expiresAt, int generation) {
	}

	private static final class ScheduledEvent {
		final long dueTick;
		final UUID playerId;
		final int generation;
		final boolean requiresActive;
		final Consumer<ServerPlayer> action;

		ScheduledEvent(long dueTick, UUID playerId, int generation, boolean requiresActive, Consumer<ServerPlayer> action) {
			this.dueTick = dueTick;
			this.playerId = playerId;
			this.generation = generation;
			this.requiresActive = requiresActive;
			this.action = action;
		}
	}

	private StarfallCastManager() {
	}

	public static void initialize() {
		ServerTickEvents.END_SERVER_TICK.register(StarfallCastManager::onServerTick);
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			ACTIVE.clear();
			EVENTS.clear();
			StarfallProtection.reset();
		});
		// Re-sync a still-open permanent throne (or a finale in progress) when the caster joins.
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			ServerPlayer player = handler.player;
			ActiveCast active = ACTIVE.get(player.getUUID());
			if (active != null) {
				int duration = active.expiresAt < 0L ? -1 : (int) Math.max(1L, active.expiresAt - serverTick);
				ServerPlayNetworking.send(player, StarfallNetworking.castPayload(player, active.stage, duration));
			}
		});
	}

	/** True while the player owns the abyssal throne (permanent stages 1-2) or its brief finale collapse. */
	public static boolean isThroneOpen(ServerPlayer player) {
		ActiveCast active = ACTIVE.get(player.getUUID());
		return active != null && active.stage >= 1 && active.stage <= 3;
	}

	// ------------------------------------------------------------------ public entry points

	public static void cast(ServerPlayer player, ItemStack stack) {
		int stage = stack.getOrDefault(ModComponents.CAST_STAGE, 0);
		if (stage <= 0) {
			castAbyss(player, stack);
		} else if (stage == 1) {
			castStarryNight(player, stack);
		} else {
			castFinale(player, stack);
		}
		// 1.75s cadence: fast enough to feel like a combo, slow enough to prevent accidental double casts.
		player.getCooldowns().addCooldown(stack, 35);
	}

	public static void dismiss(ServerPlayer player, ItemStack stack) {
		boolean wasActive = ACTIVE.remove(player.getUUID()) != null;
		cancelEvents(player.getUUID(), false);
		StarfallProtection.revoke(player);
		stack.set(ModComponents.CAST_STAGE, 0);
		setStageOnAllScepters(player, 0);
		ServerLevel level = player.level();
		StarfallNetworking.sendToNearbyIncluding(level, player.position(), FX_BROADCAST_RADIUS, player,
				StarfallNetworking.castPayload(player, 0, 0));
		removePostEffectsEverywhere(player.level().getServer());
		level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BEACON_DEACTIVATE,
				SoundSource.PLAYERS, 1.4F, 0.8F);
		if (wasActive) {
			player.sendSystemMessage(Component.translatable("message.starfall.reset").withStyle(ChatFormatting.AQUA), true);
		}
	}

	// ------------------------------------------------------------------ stage 1: 星临

	private static void castAbyss(ServerPlayer player, ItemStack stack) {
		ServerLevel level = player.level();
		int gen = beginCast(player, 1, -1);
		stack.set(ModComponents.CAST_STAGE, 1);

		sendCast(level, player, 1, -1);
		removeErrorGlitchNearby(player, 0.0);
		applyStageBuffs(player, 1);
		playStageSounds(level, player, 1);
		player.sendSystemMessage(Component.translatable("message.starfall.stage1").withStyle(ChatFormatting.AQUA), true);

		// Tear open a huge abyssal basin behind the caster, spread over four ticks.
		Vec3 behind = PortalLayout.behind(player.getYRot());
		Vec3 abyssCenter = player.position().add(behind.scale(16.5));
		for (int slice = 0; slice < 4; slice++) {
			final int s = slice;
			schedule(player, slice, gen, true, p -> TerrainDestruction.carveSlice(
					p.level(), abyssCenter, 14.0, 8.0, 800, 0xAB1551L, 0.0, s, 4));
		}

		// Opening volley: twelve void lances.
		List<LivingEntity> targets = findTargets(level, player, 44.0, 12);
		fireVolley(level, player, targets, 180.0F, true);

		// The throne is permanent: synchronized pulses keep firing once per second until dismissed.
		scheduleAbyssPulse(player, gen, 20);
	}

	private static void scheduleAbyssPulse(ServerPlayer player, int gen, int delay) {
		schedule(player, delay, gen, true, p -> {
			ServerLevel lvl = p.level();
			List<LivingEntity> pulseTargets = findTargets(lvl, p, 48.0, 7);
			if (!pulseTargets.isEmpty()) {
				fireVolley(lvl, p, pulseTargets, 75.0F, false);
				lvl.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.END_PORTAL_FRAME_FILL,
						SoundSource.PLAYERS, 1.4F, 0.55F + RANDOM.nextFloat() * 0.15F);
			}
			scheduleAbyssPulse(p, gen, 20);
		});
	}

	private static void fireVolley(ServerLevel level, ServerPlayer caster, List<LivingEntity> targets, float damage,
			boolean opening) {
		if (targets.isEmpty()) {
			return;
		}
		int variant = opening ? 0 : 1;
		int life = opening ? 14 : 10;
		for (LivingEntity target : targets) {
			if (!target.isAlive()) {
				continue;
			}
			Vec3 origin = portalOrigin(caster);
			Vec3 end = target.getEyePosition().add(0.0, -0.25, 0.0);
			StarfallNetworking.sendToNearby(level, caster.position(), FX_BROADCAST_RADIUS,
					StarfallNetworking.beamPayload(caster, origin, end, life, variant));

			dealDamage(caster, target, damage);
			// Only the opening volley tears craters; the endless once-per-second pulses must not keep
			// nibbling the terrain (and the caster's footing) forever. Craters also leave a safe disc
			// around the caster untouched.
			if (opening) {
				TerrainDestruction.carveProtected(level, target.position(), 4.2, 3.8, 280,
						target.getId() * 9176L + life, caster.position(), CASTER_SAFE_RADIUS);
			}
			if (target.isAlive()) {
				target.addEffect(new MobEffectInstance(MobEffects.GLOWING, 140, 0, false, false, true));
				if (opening) {
					target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 120, 3, false, true, true));
					target.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 90, 0, false, true, true));
					target.addEffect(new MobEffectInstance(MobEffects.LEVITATION, 28, 0, false, true, true));
				} else {
					target.addEffect(new MobEffectInstance(MobEffects.LEVITATION, 12, 0, false, true, true));
				}
				// A gentle inward tug toward the abyss behind the caster.
				Vec3 pull = caster.position().subtract(target.position());
				if (pull.lengthSqr() > 1.0E-4) {
					pull = pull.normalize().scale(opening ? 0.55 : 0.25);
					target.push(pull.x, 0.08, pull.z);
				}
			}
		}
	}

	private static Vec3 portalOrigin(ServerPlayer caster) {
		PortalDef def = PortalLayout.PORTALS.get(RANDOM.nextInt(PortalLayout.PORTALS.size()));
		return PortalLayout.center(caster.position(), caster.getYRot(), def);
	}

	// ------------------------------------------------------------------ stage 2: 星陨

	private static void castStarryNight(ServerPlayer player, ItemStack stack) {
		ServerLevel level = player.level();
		int gen = beginCast(player, 2, -1);
		stack.set(ModComponents.CAST_STAGE, 2);

		sendCast(level, player, 2, -1);
		removeErrorGlitchNearby(player, 0.0);
		applyStageBuffs(player, 2);
		playStageSounds(level, player, 2);
		player.sendSystemMessage(Component.translatable("message.starfall.stage2").withStyle(ChatFormatting.GOLD), true);
		// Clear the ground right under the caster so the sky show is unobstructed.
		player.clearFire();

		// First wave: 18 meteors, one every 8 ticks (0.4s), beginning after 0.4s.
		for (int i = 0; i < 18; i++) {
			final int index = i;
			final float size = (i % 4 == 3) ? 1.7F : 1.15F;
			final boolean golden = (i % 4 == 3);
			schedule(player, 8 + i * 8, gen, true, p -> launchMeteor(p, gen, size, golden, index));
		}
		// Second wave: 6 heavier meteors roughly 15-26 seconds in, keeping the storm alive.
		for (int j = 0; j < 6; j++) {
			final float size = 1.4F + (j % 2) * 0.35F;
			final boolean golden = true;
			final int index = 18 + j;
			schedule(player, 300 + j * 20, gen, true, p -> launchMeteor(p, gen, size, golden, index));
		}
		// The Starry Night is permanent: after the opening storm, endless meteor waves keep falling.
		scheduleMeteorLoop(player, gen, 480, 0);
	}

	private static void scheduleMeteorLoop(ServerPlayer player, int gen, int delay, int wave) {
		schedule(player, delay, gen, true, p -> {
			for (int k = 0; k < 4; k++) {
				final float size = (k == 3) ? 1.6F : (((wave + k) % 3 == 0) ? 1.45F : 1.15F);
				final boolean golden = (k == 3) || ((wave + k) % 3 == 0);
				final int index = 24 + ((wave * 4 + k) % 24);
				final int slot = k;
				schedule(p, slot * 10, gen, true, pp -> launchMeteor(pp, gen, size, golden, index));
			}
			scheduleMeteorLoop(p, gen, 160, wave + 1);
		});
	}

	private static void launchMeteor(ServerPlayer player, int gen, float size, boolean golden, int index) {
		ServerLevel level = player.level();
		Vec3 center = player.position();
		double angle = RANDOM.nextDouble() * Math.PI * 2.0;
		// Keep the whole crater clear of the caster: edge stays at least 6 blocks away at launch.
		double craterRadius = 7.0 * size;
		double distance = craterRadius + 6.0 + RANDOM.nextDouble() * 30.0;
		int x = Mth.floor(center.x + Math.cos(angle) * distance);
		int z = Mth.floor(center.z + Math.sin(angle) * distance);
		int surface = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
		double y = Math.max(level.getMinY() + 1, surface);
		Vec3 target = new Vec3(x + 0.5, y + 0.1, z + 0.5);
		int seed = 1000 + index * 97 + RANDOM.nextInt(7919);

		StarfallNetworking.sendToNearby(level, target, FX_BROADCAST_RADIUS,
				new StarfallNetworking.MeteorPayload(target.x, target.y, target.z, METEOR_LEAD_TICKS, size, golden, seed));
		level.playSound(null, target.x, target.y, target.z, SoundEvents.FIREWORK_ROCKET_LAUNCH,
				SoundSource.PLAYERS, 1.5F, 0.55F + RANDOM.nextFloat() * 0.2F);

		schedule(player, METEOR_LEAD_TICKS, gen, true, p -> meteorImpact(p, target, size, golden, index));
	}

	private static void meteorImpact(ServerPlayer caster, Vec3 target, float size, boolean golden, int index) {
		ServerLevel level = caster.level();
		double radius = 8.5 * size;
		AABB box = new AABB(target.x - radius, target.y - radius - 2.0, target.z - radius,
				target.x + radius, target.y + radius + 4.0, target.z + radius);
		List<LivingEntity> victims = level.getEntitiesOfClass(LivingEntity.class, box,
				e -> e instanceof Enemy && e.isAlive() && e != caster && e.distanceToSqr(target) <= radius * radius);

		TerrainDestruction.carveProtected(level, target, 7.0 * size, 5.5 * size, (int) (650 * size * size),
				seedOf(target) + index * 131L, caster.position(), CASTER_SAFE_RADIUS);

		for (LivingEntity victim : victims) {
			float damage = 190.0F * size + victim.getMaxHealth() * 0.10F;
			dealDamage(caster, victim, damage);
			if (victim.isAlive()) {
				victim.addEffect(new MobEffectInstance(MobEffects.GLOWING, 200, 0, false, false, true));
				victim.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 80, 1, false, true, true));
				Vec3 away = victim.position().subtract(target);
				if (away.lengthSqr() > 1.0E-4) {
					away = away.normalize().scale(0.35);
				}
				victim.push(away.x, golden ? 0.85 : 0.65, away.z);
			}
		}

		// Small chance for the big finale-worthy thunder cracks, always some punchy fireworks.
		level.playSound(null, target.x, target.y, target.z, SoundEvents.FIREWORK_ROCKET_LARGE_BLAST,
				SoundSource.PLAYERS, 2.0F, golden ? 0.65F : 0.85F);
		level.playSound(null, target.x, target.y, target.z, SoundEvents.LIGHTNING_BOLT_THUNDER,
				SoundSource.PLAYERS, golden ? 2.2F : 1.4F, golden ? 1.25F : 1.55F);
		if (golden) {
			level.playSound(null, target.x, target.y, target.z, SoundEvents.BEACON_POWER_SELECT,
					SoundSource.PLAYERS, 1.4F, 1.2F);
		}
	}

	// ------------------------------------------------------------------ stage 3: 星海归寂

	private static void castFinale(ServerPlayer player, ItemStack stack) {
		ServerLevel level = player.level();
		int gen = beginCast(player, 3, FINALE_DURATION);
		stack.set(ModComponents.CAST_STAGE, 0);
		setStageOnAllScepters(player, 0);
		Vec3 center = player.position();

		sendCast(level, player, 3, FINALE_DURATION);
		// The living 3D Starry Night sky stays until detonation (client-driven by the stage state).
		// HORROR 422/404 overload: two seconds of cracked glass, black bars and system errors.
		enableErrorGlitchNearby(player);
		schedule(player, 40, gen, true, p -> removeErrorGlitchNearby(p, FX_BROADCAST_RADIUS + 64.0));
		applyStageBuffs(player, 3);
		playStageSounds(level, player, 3);
		player.sendSystemMessage(Component.translatable("message.starfall.finale").withStyle(ChatFormatting.LIGHT_PURPLE), true);

		schedule(player, FINALE_BOOM_TICK, gen, true, p -> finaleBoom(p, center, gen));
		schedule(player, FINALE_DURATION, gen, true, p -> {
			StarfallNetworking.sendToNearbyIncluding(p.level(), center, FX_BROADCAST_RADIUS, p,
					StarfallNetworking.castPayload(p, 0, 0));
		});
	}

	private static void finaleBoom(ServerPlayer caster, Vec3 center, int gen) {
		ServerLevel level = caster.level();
		// Annihilation burst: 1500 x 1500 blocks (radius 750), 1500 damage to every enemy caught inside.
		double radius = MegaDestruction.RADIUS;
		AABB box = new AABB(center.x - radius, center.y - radius, center.z - radius,
				center.x + radius, center.y + radius, center.z + radius);
		List<LivingEntity> victims = level.getEntitiesOfClass(LivingEntity.class, box,
				e -> e instanceof Enemy && e.isAlive() && e != caster && e.distanceToSqr(center) <= radius * radius);

		for (LivingEntity victim : victims) {
			dealDamage(caster, victim, MegaDestruction.DAMAGE);
			if (victim.isAlive()) {
				Vec3 away = victim.position().subtract(center);
				if (away.lengthSqr() > 1.0E-4) {
					away = away.normalize();
				} else {
					away = new Vec3(0.0, 1.0, 0.0);
				}
				victim.push(away.x * 1.2, 1.35, away.z * 1.2);
				victim.addEffect(new MobEffectInstance(MobEffects.GLOWING, 260, 0, false, false, true));
				victim.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 120, 0, false, true, true));
			}
		}

		// Detonation shockwave, synchronized with clients.
		StarfallNetworking.sendToNearby(level, center, FX_BROADCAST_RADIUS + 64.0,
				new StarfallNetworking.ImpactPayload(center.x, center.y, center.z, 0, 1.0F, 424242));
		removePostEffectsEverywhere(caster.level().getServer());

		// 1500 x 1500 annihilation (bedrock and all): the loaded world is carved over the next ticks
		// with a small per-tick budget, and the zone is persisted so every chunk loaded later is
		// carved the same way as the crater is explored.
		MegaDestruction.trigger(level, center);
		StarfallNetworking.sendToAllLevel(level, new StarfallNetworking.MegaPayload(center.x, center.y, center.z,
				0.0F, true));

		level.playSound(null, center.x, center.y, center.z, SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 2.4F, 0.65F);
		level.playSound(null, center.x, center.y, center.z, SoundEvents.END_GATEWAY_SPAWN, SoundSource.PLAYERS, 2.0F, 0.45F);
		level.playSound(null, center.x, center.y, center.z, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.PLAYERS, 3.2F, 0.75F);
		level.playSound(null, center.x, center.y, center.z, SoundEvents.ENDER_DRAGON_GROWL, SoundSource.PLAYERS, 2.2F, 0.55F);
		level.playSound(null, center.x, center.y, center.z, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 1.5F, 0.85F);

		// Reward the caster.
		caster.setHealth(caster.getMaxHealth());
		caster.clearFire();
		caster.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 600, 6, false, true, true));
		caster.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 600, 3, false, false, true));
	}

	// ------------------------------------------------------------------ scheduling / lifecycle

	private static int beginCast(ServerPlayer player, int stage, int durationTicks) {
		UUID id = player.getUUID();
		cancelEvents(id, true);
		int gen = nextGeneration++;
		long expiresAt = durationTicks < 0 ? -1L : serverTick + durationTicks;
		ACTIVE.put(id, new ActiveCast(id, stage, expiresAt, gen));
		return gen;
	}

	private static void schedule(ServerPlayer player, int delayTicks, int generation, boolean requiresActive,
			Consumer<ServerPlayer> action) {
		EVENTS.add(new ScheduledEvent(serverTick + delayTicks, player.getUUID(), generation, requiresActive, action));
	}

	private static void cancelEvents(UUID playerId, boolean onlyActiveRequired) {
		Iterator<ScheduledEvent> it = EVENTS.iterator();
		while (it.hasNext()) {
			ScheduledEvent event = it.next();
			if (event.playerId.equals(playerId) && (!onlyActiveRequired || event.requiresActive)) {
				it.remove();
			}
		}
	}

	private static void onServerTick(MinecraftServer server) {
		serverTick++;

		if (!EVENTS.isEmpty()) {
			List<ScheduledEvent> due = new ArrayList<>();
			Iterator<ScheduledEvent> it = EVENTS.iterator();
			while (it.hasNext()) {
				ScheduledEvent event = it.next();
				if (event.dueTick <= serverTick) {
					it.remove();
					due.add(event);
				}
			}
			for (ScheduledEvent event : due) {
				ServerPlayer player = server.getPlayerList().getPlayer(event.playerId);
				if (player == null) {
					continue;
				}
				if (event.requiresActive) {
					ActiveCast active = ACTIVE.get(event.playerId);
					if (active == null || active.generation != event.generation) {
						continue;
					}
				}
				try {
					event.action.accept(player);
				} catch (RuntimeException e) {
					Starfall.LOGGER.error("Starfall scheduled action failed", e);
				}
			}
		}

		if (!ACTIVE.isEmpty()) {
			List<ActiveCast> expired = new ArrayList<>();
			for (ActiveCast active : ACTIVE.values()) {
				if (active.expiresAt >= 0L && active.expiresAt <= serverTick) {
					expired.add(active);
				}
			}
			for (ActiveCast active : expired) {
				ACTIVE.remove(active.playerId);
				onCastExpired(server, active);
			}
		}

		// Keep the permanent-stage buffs topped up (and heal the finale caster while collapsing).
		if (serverTick % 100 == 0) {
			for (ActiveCast active : ACTIVE.values()) {
				if (active.stage == 1 || active.stage == 2) {
					ServerPlayer p = server.getPlayerList().getPlayer(active.playerId);
					if (p != null) {
						applyStageBuffs(p, active.stage);
					}
				}
			}
		}
		StarfallProtection.tick(server);
	}

	private static void onCastExpired(MinecraftServer server, ActiveCast active) {
		cancelEvents(active.playerId, true);
		ServerPlayer player = server.getPlayerList().getPlayer(active.playerId);
		int clearedStage = (active.stage == 3) ? 0 : active.stage;
		if (player != null) {
			StarfallProtection.revoke(player);
			setStageOnAllScepters(player, 0);
			StarfallNetworking.sendToNearbyIncluding(player.level(), player.position(), FX_BROADCAST_RADIUS, player,
					StarfallNetworking.castPayload(player, 0, 0));
			if (active.stage != 3) {
				player.sendSystemMessage(Component.translatable("message.starfall.faded").withStyle(ChatFormatting.GRAY), true);
			}
		}
		if (player == null) {
			StarfallProtection.clear(active.playerId);
		}
		if (active.stage == 2 || active.stage == 3) {
			removePostEffectsEverywhere(server);
		}
		if (active.stage == 3 && clearedStage == 0 && player == null) {
			StarfallNetworking.sendToAll(server, new StarfallNetworking.CastPayload(-1, 0, 0, 0, 0, 0, 0));
		}
	}

	// ------------------------------------------------------------------ post effect management

	private static void enableErrorGlitchNearby(ServerPlayer caster) {
		ServerLevel level = caster.level();
		for (ServerPlayer player : PlayerLookup.around(level, caster.position(), SKY_EFFECT_RADIUS)) {
			player.addPostEffect(Starfall.ERROR_GLITCH_EFFECT);
		}
	}

	private static void removeErrorGlitchNearby(ServerPlayer caster, double radius) {
		ServerLevel level = caster.level();
		for (ServerPlayer player : level.players()) {
			if (radius <= 0.0 || player.position().distanceToSqr(caster.position()) <= radius * radius) {
				player.removePostEffect(Starfall.ERROR_GLITCH_EFFECT);
			}
		}
	}

	private static void removePostEffectsEverywhere(MinecraftServer server) {
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			player.removePostEffect(Starfall.ERROR_GLITCH_EFFECT);
		}
	}

	// ------------------------------------------------------------------ helpers

	private static void sendCast(ServerLevel level, ServerPlayer caster, int stage, int durationTicks) {
		StarfallNetworking.sendToNearbyIncluding(level, caster.position(), FX_BROADCAST_RADIUS, caster,
				StarfallNetworking.castPayload(caster, stage, durationTicks));
	}

	private static List<LivingEntity> findTargets(ServerLevel level, Player caster, double radius, int limit) {
		Vec3 center = caster.position();
		AABB box = new AABB(center.x - radius, center.y - radius, center.z - radius,
				center.x + radius, center.y + radius, center.z + radius);
		List<LivingEntity> candidates = level.getEntitiesOfClass(LivingEntity.class, box,
				e -> e instanceof Enemy && e.isAlive() && e != caster && !e.isAlliedTo(caster));
		candidates.sort(Comparator.comparingDouble(e -> e.distanceToSqr(center)));
		if (candidates.size() > limit) {
			return new ArrayList<>(candidates.subList(0, limit));
		}
		return candidates;
	}

	private static long seedOf(Vec3 pos) {
		return (long) (pos.x * 73856093.0) ^ ((long) (pos.z * 19349663.0) << 1) ^ (long) (pos.y * 83492791.0);
	}

	private static void dealDamage(ServerPlayer caster, LivingEntity target, float amount) {
		if (!(target.level() instanceof ServerLevel level) || !target.isAlive()) {
			return;
		}
		// Abyssal lances ignore vanilla mercy-invulnerability frames so every hit counts in full.
		target.damageCooldownTime = 0;
		target.hurtServer(level, level.damageSources().indirectMagic(caster, caster), amount);
	}

	private static void applyStageBuffs(ServerPlayer player, int stage) {
		switch (stage) {
			case 1 -> {
				buff(player, MobEffects.ABSORPTION, 600, 2);
				buff(player, MobEffects.RESISTANCE, 600, 1);
				buff(player, MobEffects.REGENERATION, 200, 1);
				buff(player, MobEffects.SPEED, 600, 1);
				buff(player, MobEffects.NIGHT_VISION, 1200, 0);
			}
			case 2 -> {
				buff(player, MobEffects.ABSORPTION, 800, 4);
				buff(player, MobEffects.RESISTANCE, 800, 2);
				buff(player, MobEffects.REGENERATION, 300, 2);
				buff(player, MobEffects.FIRE_RESISTANCE, 1200, 0);
				buff(player, MobEffects.SLOW_FALLING, 1200, 0);
				buff(player, MobEffects.STRENGTH, 600, 1);
			}
			case 3 -> {
				buff(player, MobEffects.ABSORPTION, 1200, 6);
				buff(player, MobEffects.RESISTANCE, 1200, 3);
				buff(player, MobEffects.REGENERATION, 600, 3);
				buff(player, MobEffects.FIRE_RESISTANCE, 1200, 0);
				buff(player, MobEffects.SLOW_FALLING, 600, 0);
				buff(player, MobEffects.STRENGTH, 1200, 2);
				player.setHealth(player.getMaxHealth());
			}
			default -> {
			}
		}
	}

	private static void buff(ServerPlayer player, Holder<MobEffect> effect, int durationTicks, int amplifier) {
		player.addEffect(new MobEffectInstance(effect, durationTicks, amplifier, false, false, true));
	}

	private static void playStageSounds(ServerLevel level, ServerPlayer caster, int stage) {
		double x = caster.getX();
		double y = caster.getY();
		double z = caster.getZ();
		switch (stage) {
			case 1 -> {
				play(level, x, y, z, SoundEvents.END_PORTAL_SPAWN, 1.8F, 0.55F);
				play(level, x, y, z, SoundEvents.EVOKER_CAST_SPELL, 1.6F, 0.5F);
				play(level, x, y, z, SoundEvents.BEACON_ACTIVATE, 1.7F, 0.55F);
				play(level, x, y, z, SoundEvents.RESPAWN_ANCHOR_CHARGE, 1.6F, 0.5F);
			}
			case 2 -> {
				play(level, x, y, z, SoundEvents.ENDER_DRAGON_GROWL, 1.5F, 0.6F);
				play(level, x, y, z, SoundEvents.LIGHTNING_BOLT_THUNDER, 2.4F, 0.8F);
				play(level, x, y, z, SoundEvents.BEACON_ACTIVATE, 2.0F, 0.42F);
				play(level, x, y, z, SoundEvents.EVOKER_CAST_SPELL, 1.8F, 0.4F);
				play(level, x, y, z, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.3F, 0.8F);
			}
			case 3 -> {
				play(level, x, y, z, SoundEvents.END_PORTAL_SPAWN, 2.2F, 0.3F);
				play(level, x, y, z, SoundEvents.WARDEN_SONIC_BOOM, 2.0F, 0.6F);
				play(level, x, y, z, SoundEvents.ENDER_DRAGON_GROWL, 1.8F, 0.4F);
				play(level, x, y, z, SoundEvents.RESPAWN_ANCHOR_CHARGE, 1.8F, 0.35F);
			}
			default -> {
			}
		}
	}

	private static void play(ServerLevel level, double x, double y, double z, SoundEvent sound, float volume,
			float pitch) {
		level.playSound(null, x, y, z, sound, SoundSource.PLAYERS, volume, pitch);
	}

	private static void setStageOnAllScepters(ServerPlayer player, int stage) {
		Inventory inventory = player.getInventory();
		for (int i = 0; i < inventory.getContainerSize(); i++) {
			ItemStack stack = inventory.getItem(i);
			if (stack.is(ModItems.STARFALL_SCEPTER) && stack.has(ModComponents.CAST_STAGE)) {
				stack.set(ModComponents.CAST_STAGE, stage);
			}
		}
		if (player.getOffhandItem().is(ModItems.STARFALL_SCEPTER)) {
			player.getOffhandItem().set(ModComponents.CAST_STAGE, stage);
		}
	}
}
