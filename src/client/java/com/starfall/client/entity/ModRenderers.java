package com.starfall.client.entity;

import com.starfall.Starfall;
import com.starfall.registry.ModEntities;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.ModelLayerRegistry;
import net.minecraft.client.model.geom.ModelLayerLocation;

public final class ModRenderers {
	public static final ModelLayerLocation ABYSSAL_BEHEMOTH_LAYER = new ModelLayerLocation(Starfall.id("abyssal_behemoth"), "main");
	public static final ModelLayerLocation FINAL_WATCHER_LAYER = new ModelLayerLocation(Starfall.id("final_watcher"), "main");

	private ModRenderers() {
	}

	public static void initialize() {
		ModelLayerRegistry.registerModelLayer(ABYSSAL_BEHEMOTH_LAYER, AbyssalBehemothModel::createBodyLayer);
		ModelLayerRegistry.registerModelLayer(FINAL_WATCHER_LAYER, FinalWatcherModel::createBodyLayer);
		EntityRendererRegistry.register(ModEntities.ABYSSAL_BEHEMOTH, AbyssalBehemothRenderer::new);
		EntityRendererRegistry.register(ModEntities.FINAL_WATCHER, FinalWatcherRenderer::new);
	}
}
