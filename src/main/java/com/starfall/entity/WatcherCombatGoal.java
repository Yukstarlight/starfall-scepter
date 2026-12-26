package com.starfall.entity;

import java.util.EnumSet;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;

/**
 * Combat movement for 终焉守望者 (Final Watcher): a hovering caster that never stands still in a
 * fight. It closes in on distant targets, circle-strafes around them at gaze range, backs away
 * when the player gets too close and swats back with a melee strike if cornered.
 */
public class WatcherCombatGoal extends Goal {
	private static final double APPROACH_DISTANCE = 16.0;
	private static final double RETREAT_DISTANCE = 6.5;
	private static final double ORBIT_RADIUS = 11.0;
	private static final int GAZE_INTERVAL = 45;
	private static final int MELEE_INTERVAL = 20;

	private final FinalWatcher watcher;
	private LivingEntity target;
	private int gazeCooldown = -1;
	private int meleeCooldown = 0;
	private int repathCooldown = 0;
	private int orbitTimer = 0;
	private float orbitDirection = 1.0F;
	private int seeTime = 0;

	public WatcherCombatGoal(FinalWatcher watcher) {
		this.watcher = watcher;
		this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
	}

	@Override
	public boolean canUse() {
		LivingEntity t = this.watcher.getTarget();
		if (t != null && t.isAlive()) {
			this.target = t;
			return true;
		}
		return false;
	}

	@Override
	public boolean canContinueToUse() {
		LivingEntity t = this.watcher.getTarget();
		return t != null && t.isAlive();
	}

	@Override
	public void start() {
		this.repathCooldown = 0;
		this.orbitTimer = 0;
		this.gazeCooldown = 15;
		this.meleeCooldown = 0;
		this.seeTime = 0;
	}

	@Override
	public void stop() {
		this.target = null;
		this.gazeCooldown = -1;
		this.seeTime = 0;
		this.watcher.getNavigation().stop();
	}

	@Override
	public boolean requiresUpdateEveryTick() {
		return true;
	}

	@Override
	public void tick() {
		LivingEntity t = this.watcher.getTarget();
		if (t == null || !t.isAlive()) {
			return;
		}
		this.target = t;
		double dist = Math.sqrt(this.watcher.distanceToSqr(t));
		boolean los = this.watcher.getSensing().hasLineOfSight(t);
		if (los) {
			this.seeTime++;
		} else {
			this.seeTime = 0;
		}
		this.watcher.getLookControl().setLookAt(t, 30.0F, 30.0F);

		// --- movement: approach when far, retreat when crowded, otherwise circle-strafe.
		if (--this.repathCooldown <= 0) {
			if (dist > APPROACH_DISTANCE) {
				this.watcher.getNavigation().moveTo(t, 1.12);
				this.repathCooldown = 10;
			} else if (dist < RETREAT_DISTANCE) {
				if (!this.moveAwayFrom(t, ORBIT_RADIUS - dist)) {
					this.watcher.getNavigation().stop();
				}
				this.orbitDirection = this.watcher.getRandom().nextBoolean() ? 1.0F : -1.0F;
				this.repathCooldown = 12;
			} else {
				if (--this.orbitTimer <= 0 || this.watcher.getNavigation().isDone()) {
					if (this.watcher.getRandom().nextFloat() < 0.25F) {
						this.orbitDirection = -this.orbitDirection;
					}
					if (!this.moveToOrbitPoint(t, this.orbitDirection)) {
						this.orbitDirection = -this.orbitDirection;
						this.moveToOrbitPoint(t, this.orbitDirection);
					}
					this.orbitTimer = 25 + this.watcher.getRandom().nextInt(25);
				}
				this.repathCooldown = 5;
			}
		}

		// --- 终焉凝视 ranged blast.
		if (this.gazeCooldown > 0) {
			this.gazeCooldown--;
		}
		if (this.gazeCooldown == 0) {
			if (los && dist <= 18.0 && this.seeTime >= 3) {
				float power = (float) Math.max(0.1, Math.min(1.0, dist / 18.0));
				this.watcher.performRangedAttack(t, power);
				this.gazeCooldown = GAZE_INTERVAL;
			} else {
				this.gazeCooldown = 8;
			}
		} else if (this.gazeCooldown < 0) {
			this.gazeCooldown = GAZE_INTERVAL;
		}

		// --- Melee swat if the target gets right up against the watcher.
		if (this.meleeCooldown > 0) {
			this.meleeCooldown--;
		}
		if (dist <= 3.6 && this.meleeCooldown <= 0 && los) {
			this.watcher.swingForAttack(InteractionHand.MAIN_HAND);
			this.watcher.doHurtTarget(getServerLevel(this.watcher), t);
			this.meleeCooldown = MELEE_INTERVAL;
		}
	}

	private boolean moveAwayFrom(LivingEntity t, double distance) {
		Vec3 away = this.watcher.position().subtract(t.position());
		away = new Vec3(away.x, 0.0, away.z);
		if (away.lengthSqr() < 1.0E-4) {
			double a = this.watcher.getRandom().nextDouble() * Math.PI * 2.0;
			away = new Vec3(Math.cos(a), 0.0, Math.sin(a));
		} else {
			away = away.normalize();
		}
		double baseX = this.watcher.getX() + away.x * distance;
		double baseZ = this.watcher.getZ() + away.z * distance;
		if (this.watcher.getNavigation().moveTo(baseX, this.watcher.getY(), baseZ, 1.18)) {
			return true;
		}
		// Straight back is blocked: try sliding off diagonally to either side.
		for (double turn : new double[]{0.9, -0.9}) {
			double cos = Math.cos(turn);
			double sin = Math.sin(turn);
			double dx = away.x * cos - away.z * sin;
			double dz = away.x * sin + away.z * cos;
			if (this.watcher.getNavigation().moveTo(this.watcher.getX() + dx * distance, this.watcher.getY(),
					this.watcher.getZ() + dz * distance, 1.18)) {
				return true;
			}
		}
		return false;
	}

	private boolean moveToOrbitPoint(LivingEntity t, float direction) {
		double baseAngle = Math.atan2(this.watcher.getZ() - t.getZ(), this.watcher.getX() - t.getX());
		double angle = baseAngle + direction * (0.55 + this.watcher.getRandom().nextFloat() * 0.45);
		double x = t.getX() + Math.cos(angle) * ORBIT_RADIUS;
		double z = t.getZ() + Math.sin(angle) * ORBIT_RADIUS;
		return this.watcher.getNavigation().moveTo(x, t.getY(), z, 1.0);
	}
}
