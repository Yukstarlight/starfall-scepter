package com.starfall.registry;

import net.fabricmc.fabric.api.loot.v3.LootTableEvents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.storage.loot.LootPool;
import net.minecraft.world.level.storage.loot.entries.LootItem;
import net.minecraft.world.level.storage.loot.predicates.LootItemRandomChanceCondition;
import net.minecraft.world.level.storage.loot.providers.number.ints.ContextIntProviders;

/**
 * Adds 命令锭 (Command Ingot) to every vanilla chest loot table (all {@code minecraft:chests/*} tables:
 * dungeon, mineshaft, stronghold, nether fortress, bastion, end city, village, shipwreck, buried
 * treasure, ruined portal, ancient city, trial chambers, bonus chest, etc.) with a 20% chance.
 */
public final class ModLoot {
	private static final float COMMAND_INGOT_CHANCE = 0.20F;

	private ModLoot() {
	}

	public static void initialize() {
		LootTableEvents.MODIFY.register((key, tableBuilder, source, registries) -> {
			if (!source.isBuiltin()) {
				return;
			}
			Identifier id = key.identifier();
			if (!id.getNamespace().equals("minecraft") || !id.getPath().startsWith("chests/")) {
				return;
			}
			LootPool.Builder pool = LootPool.lootPool()
					.setRolls(ContextIntProviders.exactly(1))
					.add(LootItem.lootTableItem(ModItems.COMMAND_INGOT)
							.when(LootItemRandomChanceCondition.randomChance(COMMAND_INGOT_CHANCE)));
			tableBuilder.withPool(pool);
		});
	}
}
