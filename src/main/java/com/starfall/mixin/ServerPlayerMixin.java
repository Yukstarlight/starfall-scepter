package com.starfall.mixin;

import com.starfall.combat.StarfallProtection;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Absolute invulnerability for the owner of the abyssal throne. Returning true from
 * {@code isInvulnerableTo} blocks every damage source in the game (void, /kill's genericKill,
 * modded damage such as Avaritia, explosions, ...), because Player.hurtServer and
 * Player.actuallyHurt both consult it before applying damage. The die() guard is a second line
 * of defence for anything that tries to bypass the damage pipeline.
 */
@Mixin(ServerPlayer.class)
public abstract class ServerPlayerMixin {
	@Inject(method = "isInvulnerableTo(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/damagesource/DamageSource;)Z",
			at = @At("HEAD"), cancellable = true)
	private void starfall$isInvulnerableTo(ServerLevel level, DamageSource source, CallbackInfoReturnable<Boolean> cir) {
		ServerPlayer self = (ServerPlayer) (Object) this;
		if (StarfallProtection.isProtected(self)) {
			cir.setReturnValue(true);
		}
	}

	@Inject(method = "die(Lnet/minecraft/world/damagesource/DamageSource;)V", at = @At("HEAD"), cancellable = true)
	private void starfall$die(DamageSource source, CallbackInfo ci) {
		ServerPlayer self = (ServerPlayer) (Object) this;
		if (StarfallProtection.isProtected(self)) {
			self.setHealth(self.getMaxHealth());
			self.clearFire();
			self.resetFallDistance();
			ci.cancel();
		}
	}
}
