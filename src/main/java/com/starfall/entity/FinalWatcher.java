package com.starfall.entity;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** 终焉守望者 — tall crowned watcher boss that blasts targets with a long-range starlight gaze. */
public class FinalWatcher extends StarfallBoss implements RangedAttackMob {
	public FinalWatcher(EntityType<? extends FinalWatcher> type, Level level) {
		super(type, level, "entity.starfall.final_watcher", BossEvent.BossBarColor.PURPLE);
	}

	public static AttributeSupplier.Builder createAttributes() {
		return MonsterAttributes.bossBase()
				.add(Attributes.MAX_HEALTH, 320.0)
				.add(Attributes.ATTACK_DAMAGE, 12.0)
				.add(Attributes.MOVEMENT_SPEED, 0.32)
				.add(Attributes.KNOCKBACK_RESISTANCE, 0.6)
				.add(Attributes.ARMOR, 6.0)
				.add(Attributes.ATTACK_KNOCKBACK, 0.8)
				.add(Attributes.FOLLOW_RANGE, 48.0)
				.add(Attributes.STEP_HEIGHT, 1.0);
	}

	@Override
	protected void registerGoals() {
		this.goalSelector.addGoal(0, new FloatGoal(this));
		this.goalSelector.addGoal(2, new WatcherCombatGoal(this));
		this.goalSelector.addGoal(6, new WaterAvoidingRandomStrollGoal(this, 0.5));
		this.goalSelector.addGoal(7, new LookAtPlayerGoal(this, Player.class, 16.0F));
		this.goalSelector.addGoal(8, new RandomLookAroundGoal(this));
		this.targetSelector.addGoal(1, new HurtByTargetGoal(this));
		this.targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
	}

	@Override
	public void performRangedAttack(LivingEntity target, float power) {
		if (!(this.level() instanceof ServerLevel level)) {
			return;
		}
		Vec3 start = this.getEyePosition();
		Vec3 end = target.getEyePosition();
		Vec3 delta = end.subtract(start);
		int steps = Math.max(4, (int) (delta.length() * 1.6));
		for (int i = 1; i <= steps; i++) {
			double f = i / (double) steps;
			level.sendParticles(i % 3 == 0 ? ParticleTypes.END_ROD : ParticleTypes.SOUL_FIRE_FLAME,
					start.x + delta.x * f, start.y + delta.y * f, start.z + delta.z * f, 1, 0.04, 0.04, 0.04, 0.0);
		}
		level.playSound(null, this.getX(), this.getY(), this.getZ(), SoundEvents.ENDERMAN_SCREAM,
				this.getSoundSource(), 1.6F, 0.75F);
		target.hurtServer(level, level.damageSources().indirectMagic(this, this), 14.0F);
		target.addEffect(new MobEffectInstance(MobEffects.GLOWING, 80, 0, false, false, true));
		target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 50, 0, false, false, true));
	}

	@Override
	protected SoundEvent getAmbientSound() {
		return SoundEvents.ENDERMAN_AMBIENT;
	}

	@Override
	protected SoundEvent getHurtSound(DamageSource source) {
		return SoundEvents.ENDERMAN_HURT;
	}

	@Override
	protected SoundEvent getDeathSound() {
		return SoundEvents.ENDERMAN_DEATH;
	}

	@Override
	protected float getSoundVolume() {
		return 1.3F;
	}
}
