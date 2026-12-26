package com.starfall.client.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.starfall.Starfall;
import com.starfall.entity.FinalWatcher;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.resources.Identifier;

public class FinalWatcherRenderer extends MobRenderer<FinalWatcher, LivingEntityRenderState, FinalWatcherModel> {
	private static final Identifier TEXTURE = Starfall.id("textures/entity/final_watcher.png");

	public FinalWatcherRenderer(EntityRendererProvider.Context context) {
		super(context, new FinalWatcherModel(context.bakeLayer(ModRenderers.FINAL_WATCHER_LAYER)), 0.9F);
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
		poseStack.scale(0.85F, 0.85F, 0.85F);
	}
}
