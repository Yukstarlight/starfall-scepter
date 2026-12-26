package com.starfall.item;

import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;

/** A dud boss spawn egg: 50% chance result when crafting a boss spawn egg. Using it just crumbles. */
public class DamagedSpawnEggItem extends Item {
	public DamagedSpawnEggItem(Properties properties) {
		super(properties);
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		ItemStack stack = player.getItemInHand(hand);
		if (level instanceof ServerLevel server) {
			server.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.TURTLE_EGG_CRACK,
					SoundSource.PLAYERS, 0.9F, 0.7F);
			server.sendParticles(ParticleTypes.SMOKE, player.getX(), player.getY() + 1.0, player.getZ(),
					12, 0.25, 0.25, 0.25, 0.02);
			if (!player.hasInfiniteMaterials()) {
				stack.shrink(1);
			}
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	@SuppressWarnings("deprecation")
	public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display,
			Consumer<Component> textConsumer, TooltipFlag flag) {
		textConsumer.accept(Component.translatable("item.starfall.damaged_spawn_egg.tooltip")
				.withStyle(ChatFormatting.DARK_GRAY));
	}
}
