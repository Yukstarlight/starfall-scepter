package com.starfall.net;

import com.starfall.Starfall;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * All client/server visual synchronization for the scepter. Every payload is server -> client;
 * the actual combat math lives entirely on the server.
 */
public final class StarfallNetworking {
	private StarfallNetworking() {
	}

	/** Tells clients that a caster entered, advanced, or cleared a stage. stage 0 = clear everything. */
	public record CastPayload(int casterId, int stage, double x, double y, double z, float yaw, int durationTicks)
			implements CustomPacketPayload {
		public static final Identifier ID = Starfall.id("cast");
		public static final Type<CastPayload> TYPE = new Type<>(ID);
		public static final StreamCodec<RegistryFriendlyByteBuf, CastPayload> CODEC = StreamCodec.composite(
				ByteBufCodecs.VAR_INT, CastPayload::casterId,
				ByteBufCodecs.VAR_INT, CastPayload::stage,
				ByteBufCodecs.DOUBLE, CastPayload::x,
				ByteBufCodecs.DOUBLE, CastPayload::y,
				ByteBufCodecs.DOUBLE, CastPayload::z,
				ByteBufCodecs.FLOAT, CastPayload::yaw,
				ByteBufCodecs.VAR_INT, CastPayload::durationTicks,
				CastPayload::new
		);

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	/** A void lance drawn from a hidden portal to a victim. variant 0 = abyssal blue, 1 = starlight gold. */
	public record BeamPayload(int casterId, double sx, double sy, double sz, double ex, double ey, double ez,
			int lifeTicks, int variant) implements CustomPacketPayload {
		public static final Identifier ID = Starfall.id("beam");
		public static final Type<BeamPayload> TYPE = new Type<>(ID);
		public static final StreamCodec<RegistryFriendlyByteBuf, BeamPayload> CODEC = StreamCodec.composite(
				ByteBufCodecs.VAR_INT, BeamPayload::casterId,
				ByteBufCodecs.DOUBLE, BeamPayload::sx,
				ByteBufCodecs.DOUBLE, BeamPayload::sy,
				ByteBufCodecs.DOUBLE, BeamPayload::sz,
				ByteBufCodecs.DOUBLE, BeamPayload::ex,
				ByteBufCodecs.DOUBLE, BeamPayload::ey,
				ByteBufCodecs.DOUBLE, BeamPayload::ez,
				ByteBufCodecs.VAR_INT, BeamPayload::lifeTicks,
				ByteBufCodecs.VAR_INT, BeamPayload::variant,
				BeamPayload::new
		);

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	/** Announces a star that will fall from the sky and strike (x,y,z) after delayTicks. */
	public record MeteorPayload(double x, double y, double z, int delayTicks, float size, boolean golden, int seed)
			implements CustomPacketPayload {
		public static final Identifier ID = Starfall.id("meteor");
		public static final Type<MeteorPayload> TYPE = new Type<>(ID);
		public static final StreamCodec<RegistryFriendlyByteBuf, MeteorPayload> CODEC = StreamCodec.composite(
				ByteBufCodecs.DOUBLE, MeteorPayload::x,
				ByteBufCodecs.DOUBLE, MeteorPayload::y,
				ByteBufCodecs.DOUBLE, MeteorPayload::z,
				ByteBufCodecs.VAR_INT, MeteorPayload::delayTicks,
				ByteBufCodecs.FLOAT, MeteorPayload::size,
				ByteBufCodecs.BOOL, MeteorPayload::golden,
				ByteBufCodecs.VAR_INT, MeteorPayload::seed,
				MeteorPayload::new
		);

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	/** A synchronized detonation. kind 0 = 星海归寂 finale, kind 1 = generic impact. */
	public record ImpactPayload(double x, double y, double z, int kind, float size, int seed)
			implements CustomPacketPayload {
		public static final Identifier ID = Starfall.id("impact");
		public static final Type<ImpactPayload> TYPE = new Type<>(ID);
		public static final StreamCodec<RegistryFriendlyByteBuf, ImpactPayload> CODEC = StreamCodec.composite(
				ByteBufCodecs.DOUBLE, ImpactPayload::x,
				ByteBufCodecs.DOUBLE, ImpactPayload::y,
				ByteBufCodecs.DOUBLE, ImpactPayload::z,
				ByteBufCodecs.VAR_INT, ImpactPayload::kind,
				ByteBufCodecs.FLOAT, ImpactPayload::size,
				ByteBufCodecs.VAR_INT, ImpactPayload::seed,
				ImpactPayload::new
		);

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	/** Broadcast while the 1500 x 1500 「星海归寂」 annihilation is spreading. active=false marks completion. */
	public record MegaPayload(double x, double y, double z, float progress, boolean active)
			implements CustomPacketPayload {
		public static final Identifier ID = Starfall.id("mega");
		public static final Type<MegaPayload> TYPE = new Type<>(ID);
		public static final StreamCodec<RegistryFriendlyByteBuf, MegaPayload> CODEC = StreamCodec.composite(
				ByteBufCodecs.DOUBLE, MegaPayload::x,
				ByteBufCodecs.DOUBLE, MegaPayload::y,
				ByteBufCodecs.DOUBLE, MegaPayload::z,
				ByteBufCodecs.FLOAT, MegaPayload::progress,
				ByteBufCodecs.BOOL, MegaPayload::active,
				MegaPayload::new
		);

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	public static void initialize() {
		PayloadTypeRegistry.clientboundPlay().register(CastPayload.TYPE, CastPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(BeamPayload.TYPE, BeamPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(MeteorPayload.TYPE, MeteorPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(ImpactPayload.TYPE, ImpactPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(MegaPayload.TYPE, MegaPayload.CODEC);
	}

	public static void sendToAllLevel(ServerLevel level, CustomPacketPayload payload) {
		for (ServerPlayer player : level.players()) {
			ServerPlayNetworking.send(player, payload);
		}
	}

	public static void sendToNearby(ServerLevel level, Vec3 center, double radius, CustomPacketPayload payload) {
		double radiusSqr = radius * radius;
		for (ServerPlayer player : level.players()) {
			if (player.position().distanceToSqr(center) <= radiusSqr) {
				ServerPlayNetworking.send(player, payload);
			}
		}
	}

	public static void sendToNearbyIncluding(ServerLevel level, Vec3 center, double radius, ServerPlayer always,
			CustomPacketPayload payload) {
		double radiusSqr = radius * radius;
		for (ServerPlayer player : level.players()) {
			if (player == always || player.position().distanceToSqr(center) <= radiusSqr) {
				ServerPlayNetworking.send(player, payload);
			}
		}
	}

	public static CastPayload castPayload(ServerPlayer caster, int stage, int durationTicks) {
		Vec3 pos = caster.position();
		return new CastPayload(caster.getId(), stage, pos.x, pos.y, pos.z, caster.getYRot(), durationTicks);
	}

	public static BeamPayload beamPayload(ServerPlayer caster, Vec3 start, Vec3 end, int lifeTicks, int variant) {
		return new BeamPayload(caster.getId(), start.x, start.y, start.z, end.x, end.y, end.z, lifeTicks, variant);
	}

	public static BlockPos blockPos(Vec3 pos) {
		return BlockPos.containing(pos);
	}

	public static void sendToAll(MinecraftServer server, CustomPacketPayload payload) {
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			ServerPlayNetworking.send(player, payload);
		}
	}
}
