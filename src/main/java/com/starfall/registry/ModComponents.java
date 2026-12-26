package com.starfall.registry;

import com.mojang.serialization.Codec;
import com.starfall.Starfall;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.codec.ByteBufCodecs;

public final class ModComponents {
	/**
	 * Current combo stage stored on the scepter stack:
	 * 0 = dormant, 1 = 星临 (abyssal eyes open), 2 = 星陨 (Starry Night + meteors).
	 * Stage 3 (星海归寂) resolves immediately back to 0 after the cast is accepted.
	 */
	public static final DataComponentType<Integer> CAST_STAGE = Registry.register(
			BuiltInRegistries.DATA_COMPONENT_TYPE,
			Starfall.id("cast_stage"),
			DataComponentType.<Integer>builder()
					.persistent(Codec.INT)
					.networkSynchronized(ByteBufCodecs.VAR_INT)
					.build()
	);

	private ModComponents() {
	}

	public static void initialize() {
		// Static initializer registers the component.
	}
}
