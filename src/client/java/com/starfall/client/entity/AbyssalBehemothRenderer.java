package com.starfall.client.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.starfall.Starfall;
import com.starfall.entity.AbyssalBehemoth;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.resources.Identifier;

public class AbyssalBehemothRenderer extends MobRenderer<AbyssalBehemoth, LivingEntityRenderState, AbyssalBehemothModel> {
	private static final Identifier TEXTURE = Starfall.id("textures/entity/abyssal_behemoth.png");

	public AbyssalBehemothRenderer(EntityRendererProvider.Context context) {
		super(context, new AbyssalBehemothModel(context.bakeLayer(ModRenderers.ABYSSAL_BEHEMOTH_LAYER)), 1.5F);
	}

	@Override
	public Identifier getTextureLocation(LivingEntityRenderState state) {
		return TEXTURE;
	}

	@Override
	public LivingEntityRenderState createRenderState() {
		return new LivingEntityRenderState();
	}

	@Override
	protected void scale(LivingEntityRenderState state, PoseStack poseStack) {
		poseStack.scale(1.0F, 1.0F, 1.0F);
	}
}
