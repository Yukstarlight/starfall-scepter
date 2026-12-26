package com.starfall;

import com.starfall.combat.MegaDestruction;
import com.starfall.combat.StarfallCastManager;
import com.starfall.net.StarfallNetworking;
import com.starfall.registry.ModComponents;
import com.starfall.registry.ModItems;
import net.fabricmc.api.ModInitializer;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class Starfall implements ModInitializer {
	public static final String MOD_ID = "starfall";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	/** Full-screen RGB tear / static glitch layered over the 3D sky during the finale's first two seconds. */
	public static final Identifier ERROR_GLITCH_EFFECT = id("error_glitch");

	@Override
	public void onInitialize() {
		ModComponents.initialize();
		com.starfall.registry.ModEntities.initialize();
		ModItems.initialize();
		com.starfall.registry.ModLoot.initialize();
		StarfallNetworking.initialize();
		StarfallCastManager.initialize();
		MegaDestruction.initialize();
		com.starfall.combat.StarfallProtection.initialize();
		LOGGER.info("Starfall Scepter initialized — the sky is listening.");
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}
