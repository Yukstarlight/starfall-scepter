package com.starfall.entity;

import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.monster.Monster;

/** Small helper so both bosses share the standard monster attribute baseline. */
final class MonsterAttributes {
	private MonsterAttributes() {
	}

	static AttributeSupplier.Builder bossBase() {
		return Monster.createMonsterAttributes();
	}
}
