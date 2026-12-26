package com.starfall.combat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Bounded, no-drop terrain carving for the early combo stages (星临 abyssal basin and beam-hit
 * craters, 星陨 meteor craters). A column-based ellipsoid crater is removed from the top down with
 * a budget, never touching bedrock-like blocks. The finale uses MegaDestruction instead.
 */
public final class TerrainDestruction {
	private TerrainDestruction() {
	}

	public static int carve(ServerLevel level, Vec3 center, double horizontalRadius, double depth, int budget,
			long seed, double safeRadius) {
		return carveSlice(level, center, horizontalRadius, depth, budget, seed, safeRadius, 0, 1, null, 0.0);
	}

	/**
	 * Carves a crater but never removes any column within {@code protectRadius} (horizontally) of
	 * {@code protectCenter} — used so stray craters and meteors can never eat the ground right under
	 * the caster's feet.
	 */
	public static int carveProtected(ServerLevel level, Vec3 center, double horizontalRadius, double depth,
			int budget, long seed, Vec3 protectCenter, double protectRadius) {
		return carveSlice(level, center, horizontalRadius, depth, budget, seed, 0.0, 0, 1, protectCenter,
				protectRadius);
	}

	/**
	 * @param slice    index of this slice (0..slices-1)
	 * @param slices   number of ticks over which the crater is spread
	 */
	public static int carveSlice(ServerLevel level, Vec3 center, double horizontalRadius, double depth, int budget,
			long seed, double safeRadius, int slice, int slices) {
		return carveSlice(level, center, horizontalRadius, depth, budget, seed, safeRadius, slice, slices, null, 0.0);
	}

	public static int carveSlice(ServerLevel level, Vec3 center, double horizontalRadius, double depth, int budget,
			long seed, double safeRadius, int slice, int slices, Vec3 protectCenter, double protectRadius) {
		if (budget <= 0 || horizontalRadius < 0.75 || depth < 0.5) {
			return 0;
		}

		double radiusSqr = horizontalRadius * horizontalRadius;
		double safeSqr = safeRadius * safeRadius;
		double protectSqr = protectRadius * protectRadius;
		int radius = Mth.ceil(horizontalRadius);
		int centerX = Mth.floor(center.x);
		int centerZ = Mth.floor(center.z);
		int topBase = Mth.floor(center.y) + 1;
		int minY = level.getMinY() + 1;
		int maxY = level.getMaxY() - 1;
		int step = Math.max(1, slices);

		List<int[]> columns = new ArrayList<>();
		for (int dx = -radius; dx <= radius; dx++) {
			for (int dz = -radius; dz <= radius; dz++) {
				int d2 = dx * dx + dz * dz;
				if (d2 <= safeSqr || d2 > radiusSqr) {
					continue;
				}
				columns.add(new int[]{dx, dz, d2});
			}
		}
		// Grow the crater outward from its center so a budget-limited slice still looks like a bowl.
		columns.sort(Comparator.comparingInt(c -> c[2]));

		int carved = 0;
		for (int index = slice; index < columns.size() && carved < budget; index += step) {
			int[] column = columns.get(index);
			int dx = column[0];
			int dz = column[1];
			if (protectCenter != null) {
				double px = centerX + dx + 0.5 - protectCenter.x;
				double pz = centerZ + dz + 0.5 - protectCenter.z;
				if (px * px + pz * pz <= protectSqr) {
					continue;
				}
			}
			double falloff = Math.sqrt(Math.max(0.0, 1.0 - column[2] / radiusSqr));
			double wobble = 0.78 + 0.38 * hash01(centerX + dx, centerZ + dz, seed);
			int columnDepth = (int) Math.round(depth * falloff * wobble);
			if (columnDepth < 1) {
				continue;
			}

			int top = Math.min(maxY, topBase);
			int bottom = Math.max(minY, topBase - columnDepth - 1);
			for (int y = top; y >= bottom && carved < budget; y--) {
				BlockPos pos = new BlockPos(centerX + dx, y, centerZ + dz);
				BlockState state = level.getBlockState(pos);
				if (state.isAir() || !state.getFluidState().isEmpty() || state.hasBlockEntity()) {
					continue;
				}
				if (state.getDestroySpeed(level, pos) < 0.0F) {
					// Bedrock, barriers, command blocks, portal frames, etc.
					continue;
				}
				if (level.setBlock(pos, state.getFluidState().createLegacyBlock(), 3, 512)) {
					carved++;
				}
			}
		}
		return carved;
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
}
