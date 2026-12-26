package com.starfall.item;

import com.starfall.registry.ModItems;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** When a boss spawn egg is crafted there is a 50% chance the result is a Damaged Spawn Egg instead. */
public final class BossEggCrafting {
	public static final float BREAK_CHANCE = 0.5F;

	private BossEggCrafting() {
	}

	public static boolean isBossEgg(ItemStack stack) {
		return stack.is(ModItems.ABYSSAL_BEHEMOTH_SPAWN_EGG) || stack.is(ModItems.FINAL_WATCHER_SPAWN_EGG);
	}

	/** Returns the original stack 50% of the time, otherwise a damaged egg of the same count. */
	public static ItemStack roll(ItemStack original, RandomSource random) {
		if (!isBossEgg(original)) {
			return original;
		}
		if (random.nextFloat() < BREAK_CHANCE) {
			return new ItemStack(ModItems.DAMAGED_SPAWN_EGG, original.getCount());
		}
		return original;
	}

	/** Used by shift-click crafting paths before the result slot is moved into the inventory. */
	public static void maybeDamageResultSlot(Slot resultSlot, RandomSource random) {
		ItemStack stack = resultSlot.getItem();
		ItemStack rolled = roll(stack, random);
		if (rolled != stack) {
			resultSlot.set(rolled);
		}
	}
}
