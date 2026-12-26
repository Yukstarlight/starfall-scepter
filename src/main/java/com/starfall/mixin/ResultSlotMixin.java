package com.starfall.mixin;

import com.starfall.item.BossEggCrafting;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ResultSlot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Normal click / drag / throw taking from the crafting result slot. */
@Mixin(ResultSlot.class)
public abstract class ResultSlotMixin {
	@Shadow
	@Final
	private Player player;

	@Inject(method = "remove", at = @At("RETURN"), cancellable = true)
	private void starfall$damageCraftedBossEgg(int amount, CallbackInfoReturnable<ItemStack> cir) {
		ItemStack result = cir.getReturnValue();
		if (BossEggCrafting.isBossEgg(result)) {
			ItemStack rolled = BossEggCrafting.roll(result, player.getRandom());
			if (rolled != result) {
				cir.setReturnValue(rolled);
			}
		}
	}
}
