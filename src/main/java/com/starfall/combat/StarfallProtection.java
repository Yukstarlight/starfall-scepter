package com.starfall.combat;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;

/**
 * 「深渊王座」 protection: while the caster keeps the abyssal throne (stage 1 星临 or stage 2 星陨,
 * plus the brief finale stage 3) open, the caster is completely invulnerable — void damage, /kill
 * and any modded damage are all ignored — and can fly by double-tapping jump like in creative mode.
 * Everything is revoked the moment the throne is dismissed or collapses.
 */
public final class StarfallProtection {
	private static final Set<UUID> PROTECTED = new HashSet<>();
	private static final Set<UUID> FLIGHT_GRANTED = new HashSet<>();

	private StarfallProtection() {
	}

	public static void initialize() {
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> onDisconnect(handler.player));
	}

	public static boolean isProtected(ServerPlayer player) {
		return PROTECTED.contains(player.getUUID());
	}

	/** Whether the player currently owns the throne and should therefore be untouchable. */
	public static boolean shouldProtect(ServerPlayer player) {
		return StarfallCastManager.isThroneOpen(player);
	}

	/** Called every server tick to keep health/fire/air topped up and manage granted flight. */
	public static void tick(MinecraftServer server) {
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			UUID id = player.getUUID();
			if (shouldProtect(player)) {
				PROTECTED.add(id);
				keepAlive(player);
				grantFlight(player);
			} else {
				PROTECTED.remove(id);
				revokeFlight(player);
			}
		}
	}

	private static void keepAlive(ServerPlayer player) {
		if (player.getHealth() < player.getMaxHealth()) {
			player.setHealth(player.getMaxHealth());
		}
		player.clearFire();
		player.setRemainingFireTicks(0);
		player.resetFallDistance();
		player.setAirSupply(player.getMaxAirSupply());
		player.setTicksFrozen(0);
		// Void immunity: if the owner somehow sinks out of the world, lift them back to the surface.
		ServerLevel level = player.level();
		if (player.getY() < level.getMinY() - 8) {
			int x = player.getBlockX();
			int z = player.getBlockZ();
			int surface = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
			double safeY = Math.max(level.getMinY() + 80.0, surface + 2.0);
			player.teleportTo(level, player.getX(), safeY, player.getZ(), java.util.Set.of(), player.getYRot(), player.getXRot(), true);
			player.resetFallDistance();
		}
	}

	private static void grantFlight(ServerPlayer player) {
		if (player.isSpectator() || player.isCreative()) {
			return;
		}
		if (!player.getAbilities().mayfly) {
			player.getAbilities().mayfly = true;
			FLIGHT_GRANTED.add(player.getUUID());
			player.onUpdateAbilities();
		}
	}

	/** Immediately removes protection and any flight we granted (used on dismiss/finale end/disconnect). */
	public static void revoke(ServerPlayer player) {
		PROTECTED.remove(player.getUUID());
		revokeFlight(player);
	}

	private static void revokeFlight(ServerPlayer player) {
		if (!FLIGHT_GRANTED.remove(player.getUUID())) {
			return;
		}
		if (!player.isCreative() && !player.isSpectator()) {
			boolean wasFlying = player.getAbilities().flying;
			player.getAbilities().mayfly = false;
			player.getAbilities().flying = false;
			player.onUpdateAbilities();
			if (wasFlying) {
				player.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 300, 0, false, false, true));
			}
		}
	}

	private static void onDisconnect(ServerPlayer player) {
		PROTECTED.remove(player.getUUID());
		revokeFlight(player);
	}

	public static void clear(java.util.UUID id) {
		PROTECTED.remove(id);
		FLIGHT_GRANTED.remove(id);
	}

	public static void reset() {
		PROTECTED.clear();
		FLIGHT_GRANTED.clear();
	}
}
