package com.starfall.client;

import com.starfall.Starfall;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import org.joml.Matrix3x2fStack;

/**
 * HORROR 422 / 404 overload. For exactly two seconds when 星海归寂 begins, the screen appears to
 * fracture: glass cracks crawl across the frame, black bars tear through the HUD, static blocks
 * and hard white flashes strobe, and blood-red system errors glitch in and out. Then it snaps away.
 */
public final class StarfallGlitchOverlay {
	private static final Identifier ELEMENT_ID = Starfall.id("starfall_error_glitch");
	private static final Identifier CRACKS = Starfall.id("textures/gui/screen_cracks.png");
	private static final String[] ERROR_CODES = {"ERROR 422", "ERROR 404", "HORROR 422", "HORROR 404"};
	private static final String[] SUBTITLES = {
			"HORROR_422 // HORROR_404",
			"REALITY.EXE HAS STOPPED WORKING",
			"SIGNAL LOST — RETRYING 0x404",
			"WORLD_TEXTURE_NOT_FOUND",
			"422 UNPROCESSABLE // 404 NOT FOUND"
	};

	private StarfallGlitchOverlay() {
	}

	public static void register() {
		HudElementRegistry.addLast(ELEMENT_ID, StarfallGlitchOverlay::render);
	}

	private static void render(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		long now = Util.getMillis();
		if (!StarfallClientState.glitchActive(now)) {
			return;
		}

		long elapsed = now - StarfallClientState.glitchStartMs();
		float progress = clamp01(elapsed / 2000.0F);
		boolean finalChaos = progress > 0.84F;

		Minecraft client = Minecraft.getInstance();
		Font font = client.font;
		int width = graphics.guiWidth();
		int height = graphics.guiHeight();
		int centerX = width / 2;
		int centerY = (int) (height * 0.30F);

		long barBucket = now / 42L;
		long slice = now / 58L;
		long textBucket = now / 155L;
		long flashBucket = now / 64L;

		// 1. Corrupted black-red frame around the screen.
		graphics.fillGradient(0, 0, width, 46, argb(215, 0x050206), 0x00000000);
		graphics.fillGradient(0, height - 54, width, height, 0x00000000, argb(230, 0x050206));
		graphics.fill(0, 0, 12, height, argb(120, 0x000000));
		graphics.fill(width - 12, 0, width, height, argb(120, 0x000000));

		// 2. Hard white flashes (a few red ones) that strobe on a 64 ms cadence.
		float flashRoll = hash(flashBucket, 404);
		boolean openingFlash = elapsed < 120L;
		boolean whiteFlash = openingFlash || flashRoll > 0.83F || (finalChaos && flashRoll > 0.66F);
		if (whiteFlash) {
			float strength = openingFlash ? 0.92F : 0.26F + 0.55F * hash(flashBucket, 422);
			int flashColor = flashRoll > 0.975F ? 0xE8F2FF : (flashRoll < 0.045F ? 0xFFD9DC : 0xFFFFFF);
			graphics.fill(0, 0, width, height, argb((int) (strength * 255.0F), flashColor));
		}

		// 3. Thin CRT scanlines.
		for (int y = 0; y < height; y += 3) {
			graphics.fill(0, y, width, y + 1, argb(46, 0x000000));
		}

		// 4. Shattered glass overlay, jittering and flickering every 58 ms.
		float crackRoll = hash(slice, 13);
		if (crackRoll > 0.14F || finalChaos) {
			int ox = (int) ((hash(slice, 31) - 0.5F) * 12.0F);
			int oy = (int) ((hash(slice, 37) - 0.5F) * 7.0F);
			int crackAlpha = (int) ((0.58F + 0.38F * hash(slice, 43)) * 255.0F);
			graphics.blit(RenderPipelines.GUI_TEXTURED, CRACKS, ox, oy, 0.0F, 0.0F, width, height, 1024, 576, 1024, 576,
					argb(crackAlpha, 0xEEF9FF));
			if (crackRoll > 0.78F) {
				// brief chromatic double-vision of the fracture lines
				graphics.blit(RenderPipelines.GUI_TEXTURED, CRACKS, ox + 5, oy - 2, 0.0F, 0.0F, width, height, 1024, 576, 1024, 576,
						argb(90, 0x6FD8FF));
			}
		}

		// 5. Black horizontal bars/tears (with rare white and red ones), plus vertical rips.
		int barCount = 8 + (int) (hash(barBucket, 2) * 6.0F) + (finalChaos ? 5 : 0);
		for (int i = 0; i < barCount; i++) {
			float sizeRoll = hash(barBucket, 200 + i);
			int barHeight = 1 + (int) (sizeRoll * sizeRoll * height * 0.17F);
			int y = (int) (hash(barBucket, 300 + i) * height);
			float shape = hash(barBucket, 400 + i);
			int x0 = 0;
			int x1 = width;
			if (shape > 0.55F) {
				x0 = (int) (hash(barBucket, 500 + i) * width * 0.42F);
			}
			if (shape > 0.82F) {
				x1 = width - (int) (hash(barBucket, 600 + i) * width * 0.36F);
			}
			if (shape < 0.22F) {
				int w = (int) (width * (0.14F + hash(barBucket, 700 + i) * 0.48F));
				x0 = (int) (hash(barBucket, 800 + i) * Math.max(1, width - w));
				x1 = Math.min(width, x0 + w);
			}
			float colorRoll = hash(barBucket, 900 + i);
			int color;
			if (colorRoll < 0.13F) {
				color = argb(235, 0xF4FBFF);
			} else if (colorRoll > 0.94F) {
				color = argb(242, 0xB00012);
			} else {
				color = argb(188 + (int) (hash(barBucket, 1000 + i) * 62.0F), 0x000000);
			}
			graphics.fill(x0, y, x1, Math.min(height, y + barHeight), color);
		}
		if (hash(barBucket, 71) > 0.58F) {
			int rips = 1 + (int) (hash(barBucket, 72) * 2.0F);
			for (int i = 0; i < rips; i++) {
				int vx = (int) (hash(barBucket, 80 + i) * width);
				int vw = 1 + (int) (hash(barBucket, 90 + i) * 11.0F);
				graphics.fill(vx, 0, Math.min(width, vx + vw), height, argb(195, 0x000000));
			}
		}

		// 6. Blocky static debris, flickering every 58 ms.
		for (int i = 0; i < 30; i++) {
			long seed = slice * 131L + i;
			int bw = 3 + (int) (hash(seed, 1) * 26.0F);
			int bh = 2 + (int) (hash(seed, 2) * 8.0F);
			int bx = (int) (hash(seed, 3) * width);
			int by = (int) (hash(seed, 4) * height);
			float roll = hash(seed, 5);
			int color;
			if (roll < 0.42F) {
				color = argb(150 + (int) (hash(seed, 6) * 80.0F), 0x000000);
			} else if (roll < 0.78F) {
				color = argb(110 + (int) (hash(seed, 6) * 110.0F), 0xEDF6FF);
			} else if (roll < 0.90F) {
				color = argb(160, 0x9AA4B0);
			} else {
				color = argb(200, 0xD21422);
			}
			graphics.fill(bx, by, Math.min(width, bx + bw), Math.min(height, by + bh), color);
		}

		// 7. Small corrupted file/error tags in the corners.
		String topLeft = hash(textBucket, 11) > 0.5F ? "ERR 0x00000422" : "SIGNAL: LOST";
		String topRight = hash(textBucket, 12) > 0.5F ? "404 // NOT FOUND" : "HORROR 422/404";
		String bottomLeft = hash(textBucket, 13) > 0.5F ? "horror422.dat" : "horror404.sys";
		String bottomRight = "REALITY.EXE";
		drawTag(graphics, font, topLeft, 18, 14, argb(235, 0xF4FBFF));
		drawTag(graphics, font, topRight, width - 18 - font.width(topRight), 14, argb(235, 0xFF3948));
		drawTag(graphics, font, bottomLeft, 18, height - 26, argb(220, 0xFF5964));
		drawTag(graphics, font, bottomRight, width - 18 - font.width(bottomRight), height - 26, argb(220, 0xF4FBFF));

		// 8. A dirty band behind the main error code so it reads through the chaos.
		int codeIndex = (int) (hash(textBucket, 77) * ERROR_CODES.length) % ERROR_CODES.length;
		if (finalChaos) {
			codeIndex = (int) ((elapsed / 90L) % ERROR_CODES.length);
		}
		String code = ERROR_CODES[codeIndex];
		float scale = 4.0F;
		int codeWidth = font.width(code);
		int jitterX = (int) ((hash(textBucket, 91) - 0.5F) * 22.0F);
		int jitterY = (int) ((hash(textBucket, 92) - 0.5F) * 8.0F);
		int bandHalf = (int) (codeWidth * scale * 0.5F) + 22;
		graphics.fill(centerX + jitterX - bandHalf, centerY + jitterY - 7, centerX + jitterX + bandHalf,
				centerY + jitterY + (int) (font.lineHeight * scale) + 9, argb(132, 0x06030A));
		graphics.fill(centerX + jitterX - bandHalf, centerY + jitterY - 7, centerX + jitterX + bandHalf,
				centerY + jitterY - 5, argb(190, 0xB00012));

		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(centerX + jitterX, centerY + jitterY);
		pose.scale(scale, scale);
		int tx = -codeWidth / 2;
		graphics.text(font, code, tx + 1, 1, argb(240, 0x000000), false);
		graphics.text(font, code, tx - 2, 0, argb(215, 0xFF1E33), false);
		graphics.text(font, code, tx + 2, 0, argb(215, 0x22E6FF), false);
		graphics.text(font, code, tx, 0, argb(255, 0xF6FCFF), false);
		pose.popMatrix();

		// 9. Glitched subtitle line underneath.
		String subtitle = SUBTITLES[(int) (hash(textBucket, 55) * SUBTITLES.length) % SUBTITLES.length];
		int subWidth = font.width(subtitle);
		int subX = centerX - subWidth / 2 + (int) ((hash(slice, 101) - 0.5F) * 18.0F);
		int subY = centerY + (int) (font.lineHeight * scale) + 16;
		graphics.fill(centerX - subWidth / 2 - 8, subY - 3, centerX + subWidth / 2 + 8, subY + font.lineHeight + 3,
				argb(150, 0x050207));
		graphics.text(font, subtitle, subX - 1, subY, argb(200, 0xFF2438), false);
		graphics.text(font, subtitle, subX + 1, subY, argb(200, 0x24DFFF), false);
		graphics.text(font, subtitle, subX, subY, argb(245, 0xFFF3F5), true);

		// 10. Final few frames: rip extra bars right through the error code.
		if (finalChaos) {
			for (int i = 0; i < 3; i++) {
				int y = centerY - 8 + (int) (hash(now / 35L, 300 + i) * (font.lineHeight * scale + 22));
				int h = 2 + (int) (hash(now / 35L, 310 + i) * 9);
				graphics.fill(0, y, width, y + h, argb(215, 0x000000));
			}
		}
	}

	private static void drawTag(GuiGraphicsExtractor graphics, Font font, String text, int x, int y, int color) {
		graphics.fill(x - 3, y - 2, x + font.width(text) + 3, y + font.lineHeight + 2, argb(165, 0x040207));
		graphics.text(font, text, x, y, color, false);
	}

	private static float clamp01(float value) {
		return Math.max(0.0F, Math.min(1.0F, value));
	}

	private static int argb(int alpha, int rgb) {
		return ((alpha & 0xFF) << 24) | (rgb & 0xFFFFFF);
	}

	private static float hash(long a, long b) {
		long h = a * 0x9E3779B97F4A7C15L ^ (b + 0x422404L) * 0xBF58476D1CE4E5B9L;
		h ^= h >>> 30;
		h *= 0xBF58476D1CE4E5B9L;
		h ^= h >>> 27;
		h *= 0x94D049BB133111EBL;
		h ^= h >>> 31;
		return (h >>> 40 & 0xFFFFFF) / (float) 0xFFFFFF;
	}
}
