package com.starfall.registry;

import com.starfall.Starfall;
import com.starfall.entity.AbyssalBehemoth;
import com.starfall.entity.FinalWatcher;
import net.fabricmc.fabric.api.biome.v1.BiomeModifications;
import net.fabricmc.fabric.api.biome.v1.BiomeSelectors;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.levelgen.Heightmap;

public final class ModEntities {
	public static final ResourceKey<EntityType<?>> ABYSSAL_BEHEMOTH_KEY = ResourceKey.create(Registries.ENTITY_TYPE,
			Starfall.id("abyssal_behemoth"));
	public static final ResourceKey<EntityType<?>> FINAL_WATCHER_KEY = ResourceKey.create(Registries.ENTITY_TYPE,
			Starfall.id("final_watcher"));

	public static final EntityType<AbyssalBehemoth> ABYSSAL_BEHEMOTH = Registry.register(BuiltInRegistries.ENTITY_TYPE,
			ABYSSAL_BEHEMOTH_KEY,
			EntityType.Builder.of(AbyssalBehemoth::new, MobCategory.MONSTER)
					.sized(2.6F, 2.5F)
					.eyeHeight(2.0F)
					.clientTrackingRange(10)
					.fireImmune()
					.notInPeaceful()
					.build(ABYSSAL_BEHEMOTH_KEY));

	public static final EntityType<FinalWatcher> FINAL_WATCHER = Registry.register(BuiltInRegistries.ENTITY_TYPE,
			FINAL_WATCHER_KEY,
			EntityType.Builder.of(FinalWatcher::new, MobCategory.MONSTER)
					.sized(1.4F, 3.0F)
					.eyeHeight(2.5F)
					.clientTrackingRange(10)
					.fireImmune()
					.notInPeaceful()
					.build(FINAL_WATCHER_KEY));

	private ModEntities() {
	}

	public static void initialize() {
		FabricDefaultAttributeRegistry.register(ABYSSAL_BEHEMOTH, AbyssalBehemoth.createAttributes());
		FabricDefaultAttributeRegistry.register(FINAL_WATCHER, FinalWatcher.createAttributes());

		SpawnPlacements.register(ABYSSAL_BEHEMOTH, SpawnPlacementTypes.ON_GROUND,
				Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Monster::checkMonsterSpawnRules);
		SpawnPlacements.register(FINAL_WATCHER, SpawnPlacementTypes.ON_GROUND,
				Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Monster::checkMonsterSpawnRules);

		// Rare night-time spawns in every Overworld biome (weight 1-2 against ~100 for zombies).
		BiomeModifications.addSpawn(BiomeSelectors.foundInOverworld(), MobCategory.MONSTER, ABYSSAL_BEHEMOTH, 1, 1, 1);
		BiomeModifications.addSpawn(BiomeSelectors.foundInOverworld(), MobCategory.MONSTER, FINAL_WATCHER, 2, 1, 1);
	}
}
