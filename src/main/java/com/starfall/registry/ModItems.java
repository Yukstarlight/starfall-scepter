package com.starfall.registry;

import com.starfall.Starfall;
import com.starfall.item.DamagedSpawnEggItem;
import com.starfall.item.StarfallScepterItem;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.component.TypedEntityData;

public final class ModItems {
	public static final ResourceKey<Item> STARFALL_SCEPTER_KEY = ResourceKey.create(Registries.ITEM, Starfall.id("starfall_scepter"));
	public static final ResourceKey<Item> FINALITY_CORE_KEY = ResourceKey.create(Registries.ITEM, Starfall.id("finality_core"));
	public static final ResourceKey<Item> INFINITE_ENERGY_KEY = ResourceKey.create(Registries.ITEM, Starfall.id("infinite_energy"));
	public static final ResourceKey<Item> COMMAND_INGOT_KEY = ResourceKey.create(Registries.ITEM, Starfall.id("command_ingot"));
	public static final ResourceKey<Item> ABYSSAL_BEHEMOTH_SPAWN_EGG_KEY = ResourceKey.create(Registries.ITEM, Starfall.id("abyssal_behemoth_spawn_egg"));
	public static final ResourceKey<Item> FINAL_WATCHER_SPAWN_EGG_KEY = ResourceKey.create(Registries.ITEM, Starfall.id("final_watcher_spawn_egg"));
	public static final ResourceKey<Item> DAMAGED_SPAWN_EGG_KEY = ResourceKey.create(Registries.ITEM, Starfall.id("damaged_spawn_egg"));

	public static final Item STARFALL_SCEPTER = Registry.register(
			BuiltInRegistries.ITEM,
			STARFALL_SCEPTER_KEY,
			new StarfallScepterItem(new Item.Properties()
					.setId(STARFALL_SCEPTER_KEY)
					.stacksTo(1)
					.rarity(Rarity.EPIC)
					.fireResistant()
					.component(ModComponents.CAST_STAGE, 0)
					.component(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true))
	);

	/** 终焉核心: crafted from one enchanted golden apple surrounded by eight blocks of netherite. */
	public static final Item FINALITY_CORE = Registry.register(
			BuiltInRegistries.ITEM,
			FINALITY_CORE_KEY,
			new Item(new Item.Properties()
					.setId(FINALITY_CORE_KEY)
					.rarity(Rarity.EPIC)
					.fireResistant())
	);

	/** 无尽能源: finality core surrounded by four nether stars. */
	public static final Item INFINITE_ENERGY = Registry.register(
			BuiltInRegistries.ITEM,
			INFINITE_ENERGY_KEY,
			new Item(new Item.Properties()
					.setId(INFINITE_ENERGY_KEY)
					.rarity(Rarity.EPIC)
					.fireResistant())
	);

	/** 命令锭: dropped rarely by the Overworld bosses; nine of them craft a command block. */
	public static final Item COMMAND_INGOT = Registry.register(
			BuiltInRegistries.ITEM,
			COMMAND_INGOT_KEY,
			new Item(new Item.Properties()
					.setId(COMMAND_INGOT_KEY)
					.rarity(Rarity.RARE)
					.fireResistant())
	);

	public static final Item ABYSSAL_BEHEMOTH_SPAWN_EGG = Registry.register(
			BuiltInRegistries.ITEM,
			ABYSSAL_BEHEMOTH_SPAWN_EGG_KEY,
			new SpawnEggItem(new Item.Properties()
					.setId(ABYSSAL_BEHEMOTH_SPAWN_EGG_KEY)
					.component(DataComponents.ENTITY_DATA, TypedEntityData.of(ModEntities.ABYSSAL_BEHEMOTH, new CompoundTag())))
	);

	public static final Item FINAL_WATCHER_SPAWN_EGG = Registry.register(
			BuiltInRegistries.ITEM,
			FINAL_WATCHER_SPAWN_EGG_KEY,
			new SpawnEggItem(new Item.Properties()
					.setId(FINAL_WATCHER_SPAWN_EGG_KEY)
					.component(DataComponents.ENTITY_DATA, TypedEntityData.of(ModEntities.FINAL_WATCHER, new CompoundTag())))
	);

	/** 损坏的刷怪蛋: 50% chance result when crafting either boss spawn egg; cannot spawn anything. */
	public static final Item DAMAGED_SPAWN_EGG = Registry.register(
			BuiltInRegistries.ITEM,
			DAMAGED_SPAWN_EGG_KEY,
			new DamagedSpawnEggItem(new Item.Properties()
					.setId(DAMAGED_SPAWN_EGG_KEY)
					.rarity(Rarity.UNCOMMON))
	);

	private ModItems() {
	}

	public static void initialize() {
		CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.COMBAT)
				.register(output -> {
					output.accept(STARFALL_SCEPTER);
					output.accept(FINALITY_CORE);
					output.accept(INFINITE_ENERGY);
					output.accept(COMMAND_INGOT);
					output.accept(DAMAGED_SPAWN_EGG);
				});
		CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.SPAWN_EGGS)
				.register(output -> {
					output.accept(ABYSSAL_BEHEMOTH_SPAWN_EGG);
					output.accept(FINAL_WATCHER_SPAWN_EGG);
				});
	}
}
