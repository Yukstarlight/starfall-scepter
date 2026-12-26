package com.starfall.mixin;

import com.starfall.item.BossEggCrafting;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Shift-click taking from the 2x2 player inventory crafting result slot. */
@Mixin(InventoryMenu.class)
public abstract class InventoryMenuMixin {
	@Inject(method = "quickMoveStack", at = @At("HEAD"))
	private void starfall$damageQuickMovedBossEgg(Player player, int slotIndex, CallbackInfoReturnable<ItemStack> cir) {
		if (slotIndex == 0) {
			InventoryMenu self = (InventoryMenu) (Object) this;
			BossEggCrafting.maybeDamageResultSlot(self.slots.get(0), player.getRandom());
		}
	}
}
