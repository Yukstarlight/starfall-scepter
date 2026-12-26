package com.starfall.item;

import com.starfall.combat.StarfallCastManager;
import com.starfall.registry.ModComponents;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;

public class StarfallScepterItem extends Item {
	public StarfallScepterItem(Properties properties) {
		super(properties);
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		ItemStack stack = player.getItemInHand(hand);

		if (!(level instanceof net.minecraft.server.level.ServerLevel) || !(player instanceof ServerPlayer serverPlayer)) {
			// The server owns all state changes; swing immediately on the client for responsiveness.
			return InteractionResult.SUCCESS;
		}

		if (player.isShiftKeyDown()) {
			StarfallCastManager.dismiss(serverPlayer, stack);
			return InteractionResult.CONSUME;
		}

		if (player.getCooldowns().isOnCooldown(stack)) {
			serverPlayer.sendSystemMessage(
					Component.translatable("message.starfall.cooldown").withStyle(ChatFormatting.AQUA), true);
			return InteractionResult.FAIL;
		}

		StarfallCastManager.cast(serverPlayer, stack);
		return InteractionResult.CONSUME;
	}

	@Override
	@SuppressWarnings("deprecation")
	public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display,
			Consumer<Component> textConsumer, TooltipFlag flag) {
		int stage = stack.getOrDefault(ModComponents.CAST_STAGE, 0);
		String stageKey = switch (stage) {
			case 1 -> "stage.starfall.abyss";
			case 2 -> "stage.starfall.sky";
			default -> "stage.starfall.idle";
		};

		textConsumer.accept(Component.translatable("item.starfall.starfall_scepter.tooltip.resonance",
				Component.translatable(stageKey)).withStyle(ChatFormatting.AQUA));
		textConsumer.accept(Component.translatable("item.starfall.starfall_scepter.tooltip.line1")
				.withStyle(ChatFormatting.GOLD));
		textConsumer.accept(Component.translatable("item.starfall.starfall_scepter.tooltip.line2")
				.withStyle(ChatFormatting.BLUE));
		textConsumer.accept(Component.translatable("item.starfall.starfall_scepter.tooltip.line3")
				.withStyle(ChatFormatting.YELLOW));
		textConsumer.accept(Component.translatable("item.starfall.starfall_scepter.tooltip.line4")
				.withStyle(ChatFormatting.DARK_AQUA));
		textConsumer.accept(Component.translatable("item.starfall.starfall_scepter.tooltip.line5")
				.withStyle(ChatFormatting.GRAY));
	}
}
