package com.starfall.client;

import com.starfall.net.StarfallNetworking;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

public final class StarfallClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		// Touch the pipelines early so they are registered before the shader manager reloads resources.
		StarfallRenderPipelines.initialize();

		com.starfall.client.entity.ModRenderers.initialize();
		StarrySkyRenderer.register();
		StarfallWorldRenderer.register();
		StarfallHudRenderer.register();
		StarfallGlitchOverlay.register();
		ClientTickEvents.END_CLIENT_TICK.register(StarfallClientState::clientTick);

		ClientPlayNetworking.registerGlobalReceiver(StarfallNetworking.CastPayload.TYPE,
				(payload, context) -> context.client().execute(() -> StarfallClientState.onCast(payload)));
		ClientPlayNetworking.registerGlobalReceiver(StarfallNetworking.BeamPayload.TYPE,
				(payload, context) -> context.client().execute(() -> StarfallClientState.onBeam(payload)));
		ClientPlayNetworking.registerGlobalReceiver(StarfallNetworking.MeteorPayload.TYPE,
				(payload, context) -> context.client().execute(() -> StarfallClientState.onMeteor(payload)));
		ClientPlayNetworking.registerGlobalReceiver(StarfallNetworking.ImpactPayload.TYPE,
				(payload, context) -> context.client().execute(() -> StarfallClientState.onImpact(payload)));
		ClientPlayNetworking.registerGlobalReceiver(StarfallNetworking.MegaPayload.TYPE,
				(payload, context) -> context.client().execute(() -> StarfallClientState.onMega(payload)));
	}
}
