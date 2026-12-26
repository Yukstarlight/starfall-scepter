package com.starfall.combat;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.starfall.Starfall;
import com.starfall.net.StarfallNetworking;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Predicate;
import java.util.stream.LongStream;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.lighting.LayerLightEventListener;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.Vec3;

/**
 * 「星海归寂」 final annihilation: a 1500 x 1500 block burst that destroys terrain (including
 * bedrock) across the whole zone and deals 1500 damage to everything caught inside it.
 *
 * <p>A full 1500-block circle spans about 6900 chunks, so instead of force-loading and generating
 * thousands of chunks during the detonation (which would freeze the server for many minutes), the
 * zone is carved in two layers:
 * <ul>
 *   <li>all chunks that are already loaded around the players are carved immediately, spread over
 *       several ticks with a small time budget and streamed back to nearby clients;</li>
 *   <li>the zone (center, radius, profile and already-carved chunk list) is persisted in the
 *       level's saved data, and any chunk inside the zone is carved the moment it is loaded or
 *       generated later, so the crater really covers the full 1500 x 1500 area as it is explored.</li>
 * </ul>
 *
 * <p>Carving is done by bulk-editing chunk sections instead of millions of individual block
 * updates: per column the terrain is sheared from its real surface down to a bowl profile (deepest
 * at the center, 2 blocks at the rim), with a 128-block-wide core that is opened all the way down
 * to the bottom of the world, removing bedrock, barriers and every other block, with only a thin
 * pillar under the caster left as a foothold. Fluids are left untouched outside the core so oceans
 * and lakes do not flood the crater.
 */
public final class MegaDestruction {
	/** Horizontal radius of the annihilation zone: diameter 1500 -> a 1500 x 1500 block area. */
	public static final double RADIUS = 750.0;
	/** Inside this radius the world is opened all the way down to minY, bedrock included. */
	public static final double CORE_RADIUS = 64.0;
	/** Damage dealt to every hostile entity caught in the burst. */
	public static final float DAMAGE = 1500.0F;
	/** Columns within this radius of the caster are kept as a standing pillar. */
	private static final double SAFE_RADIUS = 1.25;
	private static final double PAN_RIM_DEPTH = 2.0;
	private static final double PAN_CORE_DEPTH = 10.0;
	private static final long TICK_BUDGET_NANOS = 7_000_000L;
	private static final int MAX_CHUNKS_PER_TICK = 40;
	private static final int MAX_RESENDS_PER_TICK = 6;
	private static final Heightmap.Types[] HEIGHTMAP_TYPES = {
			Heightmap.Types.WORLD_SURFACE,
			Heightmap.Types.OCEAN_FLOOR,
			Heightmap.Types.MOTION_BLOCKING,
			Heightmap.Types.MOTION_BLOCKING_NO_LEAVES
	};

	private static final List<Job> JOBS = new ArrayList<>();
	private static final List<Resend> RESENDS = new ArrayList<>();
	private static final ConcurrentLinkedQueue<PendingChunk> PENDING_LAZY = new ConcurrentLinkedQueue<>();
	private static long serverTick;
	private static int lazyCarved;

	private MegaDestruction() {
	}

	public static void initialize() {
		ServerTickEvents.END_SERVER_TICK.register(MegaDestruction::onServerTick);
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			JOBS.clear();
			RESENDS.clear();
			PENDING_LAZY.clear();
		});
		ServerChunkEvents.CHUNK_LOAD.register((level, chunk, generated) -> onChunkReady(level, chunk));
		ServerChunkEvents.CHUNK_GENERATE.register((level, chunk) -> onChunkReady(level, chunk));
	}

	// ------------------------------------------------------------------ saved zones

	/** One persisted annihilation zone. */
	public static final class Zone {
		final AnnihilationZones owner;
		final double x;
		final double y;
		final double z;
		final float radius;
		final float coreRadius;
		final long seed;
		final LongOpenHashSet done;

		static final Codec<Zone> CODEC = RecordCodecBuilder.create(instance -> instance.group(
				Codec.DOUBLE.fieldOf("x").forGetter(zone -> zone.x),
				Codec.DOUBLE.fieldOf("y").forGetter(zone -> zone.y),
				Codec.DOUBLE.fieldOf("z").forGetter(zone -> zone.z),
				Codec.FLOAT.fieldOf("radius").forGetter(zone -> zone.radius),
				Codec.FLOAT.fieldOf("core_radius").forGetter(zone -> zone.coreRadius),
				Codec.LONG.fieldOf("seed").forGetter(zone -> zone.seed),
				Codec.LONG_STREAM.optionalFieldOf("done", LongStream.empty())
						.forGetter(zone -> LongStream.of(zone.done.toLongArray()))
		).apply(instance, (x, y, z, radius, coreRadius, seed, done) ->
				new Zone(null, x, y, z, radius, coreRadius, seed, done)));

		Zone(AnnihilationZones owner, double x, double y, double z, float radius, float coreRadius, long seed,
				LongStream done) {
			this.owner = owner;
			this.x = x;
			this.y = y;
			this.z = z;
			this.radius = radius;
			this.coreRadius = coreRadius;
			this.seed = seed;
			this.done = new LongOpenHashSet();
			done.forEach(this.done::add);
		}

		boolean touchesChunk(ChunkPos cp) {
			double px = Mth.clamp(x, cp.getMinBlockX(), cp.getMaxBlockX() + 1.0);
			double pz = Mth.clamp(z, cp.getMinBlockZ(), cp.getMaxBlockZ() + 1.0);
			double dx = px - x;
			double dz = pz - z;
			return dx * dx + dz * dz <= (radius + 8.0) * (radius + 8.0);
		}
	}

	/** Level saved data holding all annihilation zones. */
	public static final class AnnihilationZones extends SavedData {
		public static final Codec<AnnihilationZones> CODEC = Zone.CODEC.listOf().xmap(AnnihilationZones::new, data -> data.zones);
		public static final SavedDataType<AnnihilationZones> TYPE = new SavedDataType<>(
				Starfall.id("annihilation_zones"), AnnihilationZones::new, CODEC, DataFixTypes.SAVED_DATA_MAP_DATA);

		final List<Zone> zones;

		AnnihilationZones() {
			this.zones = new ArrayList<>();
		}

		private AnnihilationZones(List<Zone> zones) {
			this.zones = new ArrayList<>(zones.size());
			for (Zone zone : zones) {
				this.zones.add(new Zone(this, zone.x, zone.y, zone.z, zone.radius, zone.coreRadius, zone.seed,
						LongStream.of(zone.done.toLongArray())));
			}
		}

		public static AnnihilationZones get(ServerLevel level) {
			return level.getDataStorage().computeIfAbsent(TYPE);
		}

		boolean hasZones() {
			return !zones.isEmpty();
		}

		Zone add(double x, double y, double z, float radius, float coreRadius, long seed) {
			Zone zone = new Zone(this, x, y, z, radius, coreRadius, seed, LongStream.empty());
			zones.add(zone);
			setDirty();
			return zone;
		}
	}

	// ------------------------------------------------------------------ public entry point

	/**
	 * Starts the annihilation burst at {@code center} in {@code level}. Returns the number of
	 * already-loaded chunks that will be carved immediately.
	 */
	public static int trigger(ServerLevel level, Vec3 center) {
		AnnihilationZones data = AnnihilationZones.get(level);
		long seed = (long) (center.x * 73856093.0) ^ ((long) (center.z * 19349663.0) << 1) ^ 0x5EA12F5EA12FL;
		Zone zone = data.add(center.x, center.y, center.z, (float) RADIUS, (float) CORE_RADIUS, seed);

		List<ChunkPos> loaded = new ArrayList<>();
		int centerChunkX = Mth.floor(center.x) >> 4;
		int centerChunkZ = Mth.floor(center.z) >> 4;
		int chunkRange = Mth.ceil(RADIUS / 16.0) + 1;
		for (int cx = centerChunkX - chunkRange; cx <= centerChunkX + chunkRange; cx++) {
			for (int cz = centerChunkZ - chunkRange; cz <= centerChunkZ + chunkRange; cz++) {
				ChunkPos cp = new ChunkPos(cx, cz);
				if (!zone.touchesChunk(cp)) {
					continue;
				}
				if (level.getChunkSource().getChunkNow(cx, cz) != null) {
					loaded.add(cp);
				}
			}
		}
		loaded.sort(Comparator.comparingDouble(cp -> {
			double dx = cp.getMiddleBlockX() - center.x;
			double dz = cp.getMiddleBlockZ() - center.z;
			return dx * dx + dz * dz;
		}));
		if (!loaded.isEmpty()) {
			JOBS.add(new Job(level, data, zone, loaded));
		}
		Starfall.LOGGER.info("Starfall annihilation triggered at ({}, {}, {}): radius {} (1500x1500), {} loaded chunks queued",
				Mth.floor(center.x), Mth.floor(center.y), Mth.floor(center.z), RADIUS, loaded.size());
		return loaded.size();
	}

	// ------------------------------------------------------------------ ticking

	private static void onServerTick(MinecraftServer server) {
		serverTick++;

		// 1. Delayed chunk resyncs (after the light engine has applied the injected light layers).
		// Throttled per tick so nearby clients are never flooded with hundreds of chunk packets.
		if (!RESENDS.isEmpty()) {
			int sent = 0;
			Iterator<Resend> it = RESENDS.iterator();
			while (it.hasNext()) {
				Resend resend = it.next();
				if (resend.delay > 0) {
					resend.delay--;
					continue;
				}
				if (sent >= MAX_RESENDS_PER_TICK) {
					break;
				}
				it.remove();
				sendChunkToTrackingPlayers(resend.level, resend.cx, resend.cz);
				sent++;
			}
		}

		// 2. Chunks that were loaded or generated: carve them lazily if they fall inside a zone.
		if (!PENDING_LAZY.isEmpty()) {
			processPendingLazy(server);
		}

		// 3. Immediate carve jobs for chunks that were already loaded at detonation.
		if (JOBS.isEmpty()) {
			return;
		}
		long deadline = System.nanoTime() + TICK_BUDGET_NANOS;
		int budget = MAX_CHUNKS_PER_TICK;
		boolean first = true;
		Iterator<Job> jobs = JOBS.iterator();
		while (jobs.hasNext() && budget > 0 && (first || System.nanoTime() < deadline)) {
			first = false;
			Job job = jobs.next();
			while (job.index < job.pending.size() && budget > 0 && System.nanoTime() < deadline) {
				ChunkPos cp = job.pending.get(job.index++);
				budget--;
				LevelChunk chunk = job.level.getChunkSource().getChunkNow(cp.x(), cp.z());
				if (chunk == null) {
					continue;
				}
				applyToChunk(job.level, chunk, job.zone, job.data);
			}
			boolean done = job.index >= job.pending.size();
			float progress = done ? 1.0F : Math.min(0.999F, job.index / (float) job.pending.size());
			if (serverTick % 5 == 0 || done) {
				StarfallNetworking.sendToAllLevel(job.level, new StarfallNetworking.MegaPayload(
						job.zone.x, job.zone.y, job.zone.z, progress, !done));
			}
			if (serverTick % 20 == 0 || done) {
				sendProgressMessage(job, progress, done);
			}
			if (serverTick % 9 == 0 && !done) {
				playAnnihilationRumble(job, progress);
			}
			if (done) {
				jobs.remove();
				StarfallNetworking.sendToAllLevel(job.level, new StarfallNetworking.MegaPayload(
						job.zone.x, job.zone.y, job.zone.z, 1.0F, false));
				job.level.playSound(null, job.zone.x, job.zone.y, job.zone.z, net.minecraft.sounds.SoundEvents.END_GATEWAY_SPAWN,
						net.minecraft.sounds.SoundSource.PLAYERS, 4.0F, 0.35F);
				Starfall.LOGGER.info("Starfall annihilation: immediate pass finished for zone at ({}, {})",
						Mth.floor(job.zone.x), Mth.floor(job.zone.z));
			}
		}
	}

	private static void processPendingLazy(MinecraftServer server) {
		int budget = 48;
		PendingChunk pending;
		while (budget-- > 0 && (pending = PENDING_LAZY.poll()) != null) {
			if (server.getLevel(pending.level.dimension()) != pending.level) {
				continue;
			}
			LevelChunk chunk = pending.level.getChunkSource().getChunkNow(pending.cx, pending.cz);
			if (chunk == null) {
				continue;
			}
			AnnihilationZones data = AnnihilationZones.get(pending.level);
			if (!data.hasZones()) {
				continue;
			}
			for (Zone zone : data.zones) {
				if (!zone.done.contains(ChunkPos.pack(pending.cx, pending.cz)) && zone.touchesChunk(chunk.getPos())) {
					boolean hadKey = zone.done.contains(ChunkPos.pack(pending.cx, pending.cz));
					applyToChunk(pending.level, chunk, zone, data);
					if (!hadKey && zone.done.contains(ChunkPos.pack(pending.cx, pending.cz))) {
						lazyCarved++;
					}
				}
			}
		}
	}

	public static int lazyCarvedCount() {
		return lazyCarved;
	}

	public static int zoneCount(ServerLevel level) {
		return AnnihilationZones.get(level).zones.size();
	}

	private static void onChunkReady(ServerLevel level, LevelChunk chunk) {
		PENDING_LAZY.add(new PendingChunk(level, chunk.getPos().x(), chunk.getPos().z()));
	}

	private static void sendProgressMessage(Job job, float progress, boolean done) {
		int percent = Math.round(progress * 100.0F);
		Component message = (done
				? Component.translatable("message.starfall.annihilated")
				: Component.translatable("message.starfall.annihilating", percent)).withStyle(ChatFormatting.LIGHT_PURPLE);
		for (ServerPlayer player : job.level.players()) {
			double dx = player.getX() - job.zone.x;
			double dz = player.getZ() - job.zone.z;
			if (dx * dx + dz * dz <= 1100.0 * 1100.0) {
				player.sendSystemMessage(message, true);
			}
		}
	}

	private static void playAnnihilationRumble(Job job, float progress) {
		double ring = Math.max(24.0, progress * RADIUS * 0.9);
		for (ServerPlayer player : job.level.players()) {
			double dx = player.getX() - job.zone.x;
			double dz = player.getZ() - job.zone.z;
			double dist = Math.sqrt(dx * dx + dz * dz);
			if (dist > 1100.0) {
				continue;
			}
			double angle = (serverTick * 0.71 + player.getId() * 1.37) % (Math.PI * 2.0);
			double sx = job.zone.x + Math.cos(angle) * Math.min(ring, dist + 24.0);
			double sz = job.zone.z + Math.sin(angle) * Math.min(ring, dist + 24.0);
			double sy = Math.max(player.getY(), job.zone.y) + 6.0;
			if (serverTick % 27 < 9) {
				job.level.playSound(null, sx, sy, sz, net.minecraft.sounds.SoundEvents.LIGHTNING_BOLT_THUNDER,
						net.minecraft.sounds.SoundSource.PLAYERS, 3.0F, 0.45F + (serverTick % 7) * 0.04F);
			} else {
				job.level.playSound(null, sx, sy, sz, net.minecraft.sounds.SoundEvents.GENERIC_EXPLODE,
						net.minecraft.sounds.SoundSource.PLAYERS, 3.0F, 0.45F + (serverTick % 7) * 0.04F);
			}
		}
	}

	// ------------------------------------------------------------------ chunk application / bulk carve

	private static void applyToChunk(ServerLevel level, LevelChunk chunk, Zone zone, AnnihilationZones data) {
		ChunkPos cp = chunk.getPos();
		long key = ChunkPos.pack(cp.x(), cp.z());
		if (!zone.touchesChunk(cp) || !zone.done.add(key)) {
			return;
		}
		data.setDirty();
		if (carveChunk(level, chunk, zone)) {
			queueResend(level, cp, 3);
		}
	}

	private static void queueResend(ServerLevel level, ChunkPos cp, int delay) {
		RESENDS.add(new Resend(level, cp.x(), cp.z(), delay));
	}

	private static void sendChunkToTrackingPlayers(ServerLevel level, int cx, int cz) {
		LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
		if (chunk == null) {
			return;
		}
		for (ServerPlayer player : level.players()) {
			if (player.getChunkTrackingView().isInViewDistance(cx, cz)) {
				player.connection.send(new ClientboundLevelChunkWithLightPacket(chunk, level.getChunkSource().getLightEngine(),
						null, null));
			}
		}
	}

	/** Bulk-carves one chunk. Returns true if any block was removed. */
	private static boolean carveChunk(ServerLevel level, LevelChunk chunk, Zone zone) {
		ChunkPos cp = chunk.getPos();
		int baseX = cp.getMinBlockX();
		int baseZ = cp.getMinBlockZ();
		int minY = level.getMinY();
		double radius = zone.radius;
		double core = Math.min(zone.coreRadius, radius);
		double safeSqr = SAFE_RADIUS * SAFE_RADIUS;
		double cx = zone.x;
		double cz = zone.z;

		int[] top = new int[256];
		int[] bottom = new int[256];
		boolean any = false;
		int minSecY = Integer.MAX_VALUE;
		int maxSecY = Integer.MIN_VALUE;

		for (int lz = 0; lz < 16; lz++) {
			for (int lx = 0; lx < 16; lx++) {
				double wx = baseX + lx + 0.5;
				double wz = baseZ + lz + 0.5;
				double dx = wx - cx;
				double dz = wz - cz;
				double d2 = dx * dx + dz * dz;
				if (d2 > radius * radius) {
					continue;
				}
				int idx = lx | lz << 4;
				bottom[idx] = 1;
				top[idx] = 0;
				if (d2 <= safeSqr) {
					// Thin pillar under the caster stays untouched.
					continue;
				}
				int maxY = level.getMaxY() - 1;
				int hmTop = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, lx, lz) - 1;
				// Scan a few blocks above the heightmap value down to the real highest block: decorative
				// plants and other non-air blocks are sometimes missing from WORLD_SURFACE right after
				// generation and must be carved too.
				int startY = Math.min(maxY, hmTop + 8);
				int topY = minY - 1;
				for (int y = startY; y >= minY; y--) {
					if (!stateAt(chunk, lx, y, lz).isAir()) {
						topY = y;
						break;
					}
				}
				if (topY < minY) {
					continue;
				}
				double d = Math.sqrt(d2);
				int colBottom;
				boolean isCore = d <= core;
				if (isCore) {
					colBottom = minY;
				} else {
					// Classic bowl falloff: 1 at the core edge, 0 at the rim.
					double u = Math.min(1.0, Math.max(0.0, (d - core) / Math.max(1.0, radius - core)));
					double falloff = Math.max(0.0, 1.0 - u * u);
					double wobble = 0.82 + 0.36 * hash01(Mth.floor(wx), Mth.floor(wz), zone.seed);
					int depth = (int) Math.round((PAN_RIM_DEPTH + PAN_CORE_DEPTH * Math.pow(falloff, 1.5)) * wobble);
					if (depth < 1) {
						continue;
					}
					colBottom = topY - depth + 1;
					if (colBottom < minY) {
						colBottom = minY;
					}
					// Leave fluids and everything beneath them intact outside the core so oceans do not drain.
					for (int y = topY; y >= colBottom; y--) {
						if (!stateAt(chunk, lx, y, lz).getFluidState().isEmpty()) {
							colBottom = y + 1;
							break;
						}
					}
					if (colBottom > topY) {
						continue;
					}
				}
				top[idx] = topY;
				bottom[idx] = colBottom;
				any = true;
				minSecY = Math.min(minSecY, colBottom >> 4);
				maxSecY = Math.max(maxSecY, topY >> 4);
			}
		}
		if (!any) {
			return false;
		}

		// 1. Clear the block states section by section (fast direct palette writes).
		BlockState air = Blocks.AIR.defaultBlockState();
		int cleared = 0;
		for (int lz = 0; lz < 16; lz++) {
			for (int lx = 0; lx < 16; lx++) {
				int idx = lx | lz << 4;
				int b = bottom[idx];
				int t = top[idx];
				if (b > t) {
					continue;
				}
				for (int y = b; y <= t; y++) {
					LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(y));
					BlockState state = section.getBlockState(lx, y & 15, lz);
					if (state.isAir()) {
						continue;
					}
					section.setBlockState(lx, y & 15, lz, air, false);
					cleared++;
				}
			}
		}
		if (cleared == 0) {
			return false;
		}

		// 2. Remove block entities whose blocks vanished.
		List<BlockPos> blockEntities = new ArrayList<>(chunk.getBlockEntities().keySet());
		for (BlockPos pos : blockEntities) {
			int lx = pos.getX() & 15;
			int lz = pos.getZ() & 15;
			int idx = lx | lz << 4;
			int b = bottom[idx];
			int t = top[idx];
			if (b <= t && pos.getY() >= b && pos.getY() <= t) {
				chunk.removeBlockEntity(pos);
			}
		}

		// 3. Rebuild the four live heightmaps for carved columns (raw bit storage write).
		int heightBits = Mth.ceillog2(chunk.getHeight() + 1);
		long[][] rawByType = new long[HEIGHTMAP_TYPES.length][];
		Predicate<BlockState>[] predicates = new Predicate[HEIGHTMAP_TYPES.length];
		for (int i = 0; i < HEIGHTMAP_TYPES.length; i++) {
			rawByType[i] = chunk.getOrCreateHeightmapUnprimed(HEIGHTMAP_TYPES[i]).getRawData();
			predicates[i] = HEIGHTMAP_TYPES[i].isOpaque();
		}
		for (int lz = 0; lz < 16; lz++) {
			for (int lx = 0; lx < 16; lx++) {
				int idx = lx | lz << 4;
				int b = bottom[idx];
				int t = top[idx];
				if (b > t) {
					continue;
				}
				int columnIndex = lx | lz << 4;
				for (int i = 0; i < HEIGHTMAP_TYPES.length; i++) {
					Predicate<BlockState> predicate = predicates[i];
					int h = minY;
					for (int y = b - 1; y >= minY; y--) {
						if (predicate.test(stateAt(chunk, lx, y, lz))) {
							h = y + 1;
							break;
						}
					}
					writeHeight(rawByType[i], columnIndex, h - minY, heightBits);
				}
			}
		}
		// Sky light source tracking must match the new terrain for future light updates.
		chunk.initializeLightSources();

		// 4. Inject matching light data for every touched section: carved cells become fully sky-lit.
		ThreadedLevelLightEngine light = level.getChunkSource().getLightEngine();
		LayerLightEventListener skyListener = light.getLayerListener(LightLayer.SKY);
		LayerLightEventListener blockListener = light.getLayerListener(LightLayer.BLOCK);
		for (int sectionY = minSecY; sectionY <= maxSecY; sectionY++) {
			int secMinY = sectionY << 4;
			int secMaxY = secMinY + 15;
			boolean touched = false;
			for (int ld = 0; ld < 256 && !touched; ld++) {
				int b = bottom[ld];
				int t = top[ld];
				if (b <= t && b <= secMaxY && t >= secMinY) {
					touched = true;
				}
			}
			if (!touched) {
				continue;
			}
			LevelChunkSection section = chunk.getSection(chunk.getSectionIndexFromSectionY(sectionY));
			SectionPos sectionPos = SectionPos.of(cp, sectionY);
			if (section.hasOnlyAir()) {
				light.queueSectionData(LightLayer.SKY, sectionPos, new DataLayer(15));
				light.queueSectionData(LightLayer.BLOCK, sectionPos, new DataLayer(0));
				light.updateSectionStatus(sectionPos, true);
				continue;
			}
			DataLayer oldSky = skyListener.getDataLayerData(sectionPos);
			DataLayer newSky = oldSky != null ? oldSky.copy() : new DataLayer(15);
			DataLayer oldBlock = blockListener.getDataLayerData(sectionPos);
			DataLayer newBlock = oldBlock != null ? oldBlock.copy() : new DataLayer(0);
			for (int lz = 0; lz < 16; lz++) {
				for (int lx = 0; lx < 16; lx++) {
					int idx = lx | lz << 4;
					int b = bottom[idx];
					int t = top[idx];
					if (b > t) {
						continue;
					}
					int y0 = Math.max(b, secMinY);
					int y1 = Math.min(t, secMaxY);
					for (int y = y0; y <= y1; y++) {
						newSky.set(lx, y & 15, lz, 15);
						newBlock.set(lx, y & 15, lz, 0);
					}
				}
			}
			light.queueSectionData(LightLayer.SKY, sectionPos, newSky);
			light.queueSectionData(LightLayer.BLOCK, sectionPos, newBlock);
		}
		light.tryScheduleUpdate();
		// ChunkSkyLightSources was rebuilt above; mark dirty so the crater is saved with the world.
		chunk.markUnsaved();
		return true;
	}

	private static BlockState stateAt(LevelChunk chunk, int lx, int y, int lz) {
		return chunk.getSection(chunk.getSectionIndex(y)).getBlockState(lx, y & 15, lz);
	}

	/** Writes one heightmap entry using the same layout as SimpleBitStorage (valuesPerLong = 64 / bits). */
	private static void writeHeight(long[] raw, int index, int value, int bits) {
		int valuesPerLong = 64 / bits;
		int cellIndex = index / valuesPerLong;
		int bitIndex = (index - cellIndex * valuesPerLong) * bits;
		long mask = (1L << bits) - 1L;
		raw[cellIndex] = (raw[cellIndex] & ~(mask << bitIndex)) | ((value & mask) << bitIndex);
	}

	private static float hash01(int x, int z, long seed) {
		long h = seed ^ (x * 0x9E3779B97F4A7C15L) ^ (z * 0xC2B2AE3D27D4EB4FL);
		h ^= h >>> 33;
		h *= 0xFF51AFD7ED558CCDL;
		h ^= h >>> 33;
		h *= 0xC4CEB9FE1A85EC53L;
		h ^= h >>> 33;
		return (h >>> 40 & 0xFFFFFF) / (float) 0xFFFFFF;
	}

	// ------------------------------------------------------------------ small holder types

	private static final class Job {
		final ServerLevel level;
		final AnnihilationZones data;
		final Zone zone;
		final List<ChunkPos> pending;
		int index;

		Job(ServerLevel level, AnnihilationZones data, Zone zone, List<ChunkPos> pending) {
			this.level = level;
			this.data = data;
			this.zone = zone;
			this.pending = pending;
		}
	}

	private static final class Resend {
		final ServerLevel level;
		final int cx;
		final int cz;
		int delay;

		Resend(ServerLevel level, int cx, int cz, int delay) {
			this.level = level;
			this.cx = cx;
			this.cz = cz;
			this.delay = delay;
		}
	}

	private record PendingChunk(ServerLevel level, int cx, int cz) {
	}
}
