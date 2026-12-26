package com.starfall.effect;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/**
 * Deterministic layout of the thirteen abyssal eyes that open behind the caster.
 *
 * <p>The eyes form a wide, symmetric royal crown/fan with intentionally large negative space:
 * one colossal sovereign eye above the caster, then three pairs of wings stepping outwards
 * and upwards. Shared by the server (beam origins) and the client renderer.
 */
public final class PortalLayout {
	public record PortalDef(double side, double back, double height, double width, double heightRatio, double phase,
			int layer) {
	}

	public static final List<PortalDef> PORTALS = build();

	private PortalLayout() {
	}

	private static List<PortalDef> build() {
		List<PortalDef> list = new ArrayList<>(13);

		// The Sovereign Eye — a tall rift crowning the caster.
		list.add(new PortalDef(0.0, 5.4, 8.4, 4.6, 1.16, 0.4, 0));

		// Inner crown wings: two large eyes floating to the left and right of the sovereign eye.
		addPair(list, 4.8, 4.4, 5.1, 2.8, 1.20, 0.9, 1);

		// Upper and lower middle wings, widely spaced.
		addPair(list, 8.0, 5.2, 7.5, 2.0, 1.18, 2.0, 2);
		addPair(list, 7.3, 4.8, 3.3, 2.15, 1.16, 3.1, 1);

		// Outer wings.
		addPair(list, 11.0, 5.8, 5.7, 1.7, 1.16, 4.0, 2);
		addPair(list, 10.4, 5.5, 2.1, 1.75, 1.14, 4.8, 1);

		// Far crown tips, slender and high.
		addPair(list, 13.7, 6.0, 8.4, 1.35, 1.14, 5.5, 2);

		return List.copyOf(list);
	}

	private static void addPair(List<PortalDef> list, double side, double back, double height, double width,
			double ratio, double phase, int layer) {
		list.add(new PortalDef(side, back, height, width, ratio, phase, layer));
		list.add(new PortalDef(-side, back, height, width, ratio, phase + Math.PI, layer));
	}

	public static Vec3 behind(float yawDeg) {
		double r = Math.toRadians(yawDeg);
		return new Vec3(Math.sin(r), 0.0, -Math.cos(r));
	}

	public static Vec3 right(float yawDeg) {
		double r = Math.toRadians(yawDeg);
		return new Vec3(-Math.cos(r), 0.0, -Math.sin(r));
	}

	/** World-space center of a portal anchored at {@code anchor} with the caster's yaw. */
	public static Vec3 center(Vec3 anchor, float yawDeg, PortalDef def) {
		Vec3 b = behind(yawDeg);
		Vec3 r = right(yawDeg);
		return anchor.add(b.scale(def.back())).add(r.scale(def.side())).add(0.0, def.height(), 0.0);
	}
}
