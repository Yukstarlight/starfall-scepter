package com.starfall.client;

import com.starfall.Starfall;
import java.util.Locale;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import org.joml.Matrix3x2fStack;

public final class StarfallHudRenderer {
	private static final Identifier VIGNETTE = Starfall.id("textures/gui/vignette.png");
	private static final Identifier ELEMENT_ID = Starfall.id("starfall_hud");

	private StarfallHudRenderer() {
	}

	public static void register() {
		HudElementRegistry.addFirst(ELEMENT_ID, StarfallHudRenderer::render);
	}

	private static void render(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft client = Minecraft.getInstance();
		if (client.player == null) {
			return;
		}
		long now = Util.getMillis();
		int width = graphics.guiWidth();
		int height = graphics.guiHeight();

		// 1. Deep-sea vignette while any phenomenon is active.
		float vignette = StarfallClientState.vignetteAlpha(now);
		if (vignette > 0.01F) {
			int alpha = (int) (Math.min(1.0F, vignette) * 255.0F);
			graphics.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, VIGNETTE,
					0, 0, 0.0F, 0.0F, width, height, 512, 512, 512, 512, argb(alpha, 0xFFFFFF));
		}

		// 2. Screen flash on cast / impact / detonation.
		int flash = StarfallClientState.flashColor(now);
		if (((flash >>> 24) & 0xFF) > 0) {
			graphics.fill(0, 0, width, height, flash);
		}

		// 3. Active stage strip above the hotbar.
		renderStageStrip(graphics, client.font, width, height, now);
		renderMegaStrip(graphics, client.font, width, height, now);

		// 4. Cinematic skill banner.
		StarfallClientState.Banner banner = StarfallClientState.currentBanner(now);
		if (banner != null) {
			renderBanner(graphics, client.font, banner, width, height, now);
		}
	}

	private static void renderStageStrip(GuiGraphicsExtractor graphics, Font font, int width, int height, long now) {
		int stage = StarfallClientState.stage();
		if (stage != StarfallClientState.STAGE_ABYSS && stage != StarfallClientState.STAGE_SKY) {
			return;
		}
		boolean abyss = stage == StarfallClientState.STAGE_ABYSS;
		Component line = Component.translatable(abyss ? "hud.starfall.stage1" : "hud.starfall.stage2");
		Component hint = Component.translatable(abyss ? "hud.starfall.next1" : "hud.starfall.next2");
		int accent = abyss ? 0x7ADFFF : 0xFFD67A;
		int centerX = width / 2;
		int y = height - 112;
		graphics.text(font, line, centerX - font.width(line) / 2, y, argb(225, accent), true);
		graphics.text(font, hint, centerX - font.width(hint) / 2, y + 11, argb(165, 0xD8E9FF), true);
	}

	private static void renderMegaStrip(GuiGraphicsExtractor graphics, Font font, int width, int height, long now) {
		if (!StarfallClientState.megaActive() || now - StarfallClientState.megaLastPulseMs() > 3000L) {
			return;
		}
		float progress = Math.max(0.0F, Math.min(1.0F, StarfallClientState.megaProgress()));
		int percent = Math.round(progress * 100.0F);
		Component line = Component.translatable("hud.starfall.mega", percent);
		int centerX = width / 2;
		int y = height - 112;
		int accent = 0xFFD9C2;
		graphics.text(font, line, centerX - font.width(line) / 2, y, argb(240, accent), true);
		int barWidth = 220;
		int barX = centerX - barWidth / 2;
		int barY = y + 14;
		graphics.fill(barX - 1, barY - 1, barX + barWidth + 1, barY + 5, argb(185, 0x0A0714));
		graphics.fillGradient(barX, barY, barX + barWidth, barY + 4, argb(230, 0x7C5CFF), argb(230, 0xFFD27A));
		int fill = (int) (barWidth * progress);
		if (fill > 0) {
			graphics.fill(barX, barY, barX + fill, barY + 4, argb(240, 0xF4FBFF));
		}
	}

	private static void renderBanner(GuiGraphicsExtractor graphics, Font font, StarfallClientState.Banner banner,
			int width, int height, long now) {
		long elapsed = now - banner.startMs();
		float fadeIn = clamp01(elapsed / 380.0F);
		float fadeOut = clamp01((banner.durationMs() - elapsed) / 750.0F);
		float alpha = Math.min(easeOutCubic(fadeIn), fadeOut);
		if (alpha <= 0.005F) {
			return;
		}

		int accent = banner.accent() & 0xFFFFFF;
		int centerX = width / 2;
		int baseY = (int) (height * 0.17F);
		String title = banner.title().getString();
		String subtitle = banner.subtitle().getString();

		// Ornamental lines with a small central spark.
		int lineAlpha = (int) (alpha * 185.0F);
		int lineY = baseY - 26;
		int halfSpan = Math.max(110, Math.min(210, 70 + title.length() * 42));
		graphics.fillGradient(centerX - halfSpan, lineY, centerX - 46, lineY + 2, argb(0, accent), argb(lineAlpha, accent));
		graphics.fillGradient(centerX + 46, lineY, centerX + halfSpan, lineY + 2, argb(lineAlpha, accent), argb(0, accent));
		graphics.fill(centerX - 14, lineY - 2, centerX + 14, lineY + 4, argb((int) (alpha * 200.0F), accent));
		graphics.fill(centerX - 4, lineY - 5, centerX + 4, lineY + 7, argb((int) (alpha * 240.0F), 0xF4FBFF));
		// tiny trailing stars
		graphics.fill(centerX - 26, lineY - 1, centerX - 22, lineY + 3, argb((int) (alpha * 220.0F), 0xFFFFFF));
		graphics.fill(centerX + 22, lineY - 1, centerX + 26, lineY + 3, argb((int) (alpha * 220.0F), 0xFFFFFF));

		// Title with layered glow.
		float scale = title.length() <= 2 ? 3.8F : (title.length() == 3 ? 3.1F : 2.6F);
		int titleWidth = font.width(title);
		float slide = (1.0F - easeOutCubic(fadeIn)) * -10.0F + (float) Math.sin(elapsed * 0.0015) * 1.2F;
		int titleColor = argb((int) (alpha * 255.0F), 0xF7FCFF);
		int glowColor = argb((int) (alpha * 150.0F), accent);
		int shadowColor = argb((int) (alpha * 220.0F), 0x06102E);

		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(centerX, baseY + slide);
		pose.scale(scale, scale);
		int tx = -titleWidth / 2;
		// A soft halo plus the built-in drop shadow keeps complex CJK glyphs crisp over the painting.
		graphics.text(font, title, tx, 0, glowColor, false);
		graphics.text(font, title, tx + 1, 1, shadowColor, false);
		graphics.text(font, title, tx, 0, titleColor, true);
		pose.popMatrix();

		// Subtitle.
		int subWidth = font.width(subtitle);
		int subY = baseY + (int) (font.lineHeight * scale) + 12;
		int subColor = argb((int) (alpha * 232.0F), 0xFFF0D2);
		int subX = centerX - subWidth / 2;
		int subOutline = argb((int) (alpha * 225.0F), 0x040918);
		graphics.text(font, subtitle, subX - 1, subY, subOutline, false);
		graphics.text(font, subtitle, subX + 1, subY, subOutline, false);
		graphics.text(font, subtitle, subX, subY - 1, subOutline, false);
		graphics.text(font, subtitle, subX, subY + 1, subOutline, false);
		graphics.text(font, subtitle, subX + 1, subY + 1, argb((int) (alpha * 210.0F), 0x050B20), false);
		graphics.text(font, subtitle, subX, subY, subColor, false);
		// Subtitle side dashes.
		int subLineY = subY + 4;
		int subGap = subWidth / 2 + 12;
		graphics.fillGradient(centerX - subGap - 64, subLineY, centerX - subGap, subLineY + 1, argb(0, accent), argb((int) (alpha * 160.0F), accent));
		graphics.fillGradient(centerX + subGap, subLineY, centerX + subGap + 64, subLineY + 1, argb((int) (alpha * 160.0F), accent), argb(0, accent));
	}

	private static float clamp01(float value) {
		return Math.max(0.0F, Math.min(1.0F, value));
	}

	private static float easeOutCubic(float t) {
		float inv = 1.0F - t;
		return 1.0F - inv * inv * inv;
	}

	private static int argb(int alpha, int rgb) {
		return ((alpha & 0xFF) << 24) | (rgb & 0xFFFFFF);
	}
}
