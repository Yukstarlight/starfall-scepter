package com.starfall.mixin;

import com.starfall.item.BossEggCrafting;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.ResultSlot;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Number-key / offhand swap (hotbar swap) on the crafting result slot moves the stack straight out of
 * the result slot without going through ResultSlot.remove, so roll the 50% damage chance here too.
 */
@Mixin(AbstractContainerMenu.class)
public abstract class AbstractContainerMenuMixin {
	@Inject(method = "clicked", at = @At("HEAD"))
	private void starfall$damageSwappedBossEgg(int slotIndex, int buttonNum, ContainerInput containerInput, Player player,
			CallbackInfo ci) {
		if (containerInput != ContainerInput.SWAP || slotIndex < 0) {
			return;
		}
		AbstractContainerMenu self = (AbstractContainerMenu) (Object) this;
		if (slotIndex >= self.slots.size()) {
			return;
		}
		Slot slot = self.slots.get(slotIndex);
		if (!(slot instanceof ResultSlot)) {
			return;
		}
		if (buttonNum < 0 || buttonNum >= 41 || !player.getInventory().getItem(buttonNum).isEmpty()) {
			return;
		}
		BossEggCrafting.maybeDamageResultSlot(slot, player.getRandom());
	}
}
