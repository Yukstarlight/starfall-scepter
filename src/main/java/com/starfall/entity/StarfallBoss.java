package com.starfall.entity;

import com.starfall.registry.ModItems;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

/**
 * Shared base for the two Overworld bosses (深渊巨兽 / 终焉守望者): boss bar, no natural despawn,
 * and a very small rare drop table (at most one item per kill):
 * netherite ingot, diamond block, nether star, finality core or command ingot.
 */
public abstract class StarfallBoss extends Monster {
	private final ServerBossEvent bossEvent;

	protected StarfallBoss(EntityType<? extends StarfallBoss> type, Level level, String nameKey,
			BossEvent.BossBarColor color) {
		super(type, level);
		this.xpReward = 40;
		this.bossEvent = new ServerBossEvent(this.getUUID(), Component.translatable(nameKey), color,
				BossEvent.BossBarOverlay.PROGRESS);
	}

	@Override
	public void tick() {
		super.tick();
		this.bossEvent.setProgress(this.getHealth() / this.getMaxHealth());
	}

	@Override
	public void startSeenByPlayer(ServerPlayer player) {
		super.startSeenByPlayer(player);
		this.bossEvent.addPlayer(player);
	}

	@Override
	public void stopSeenByPlayer(ServerPlayer player) {
		super.stopSeenByPlayer(player);
		this.bossEvent.removePlayer(player);
	}

	@Override
	public void die(DamageSource source) {
		this.bossEvent.setProgress(0.0F);
		this.bossEvent.removeAllPlayers();
		super.die(source);
	}

	@Override
	public boolean removeWhenFarAway(double distanceToClosestPlayer) {
		return false;
	}

	@Override
	protected void dropCustomDeathLoot(ServerLevel level, DamageSource source, boolean killedByPlayer) {
		super.dropCustomDeathLoot(level, source, killedByPlayer);
		// One roll, at most one drop: 0.28 netherite ingot, 0.12 diamond block, 0.10 nether star,
		// 0.13 finality core, 0.15 command ingot, remaining 22% nothing.
		float roll = this.random.nextFloat();
		ItemStack drop = null;
		if (roll < 0.28F) {
			drop = new ItemStack(Items.NETHERITE_INGOT);
		} else if (roll < 0.40F) {
			drop = new ItemStack(Items.DIAMOND_BLOCK);
		} else if (roll < 0.50F) {
			drop = new ItemStack(Items.NETHER_STAR);
		} else if (roll < 0.63F) {
			drop = new ItemStack(ModItems.FINALITY_CORE);
		} else if (roll < 0.78F) {
			drop = new ItemStack(ModItems.COMMAND_INGOT);
		}
		if (drop != null) {
			this.spawnAtLocation(level, drop);
		}
	}
}
