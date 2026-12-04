package dev.nexoclient.nexomod.hud;

/**
 * Hand-worked checks for {@link NexoWaypointMath}: which side of the screen a
 * point lands on for each of the four directions, behind the view, and the two
 * rotation conventions the sound radar documents (yaw 0 faces +Z with the right
 * hand at -X; yaw 90 faces -X; positive pitch looks down).
 */
public final class WaypointCheck {
	private static final int W = 800;
	private static final int H = 450;
	private static final int EDGE = 14;
	private static final double FOV = Math.toRadians(70);
	private static int failures;

	private static NexoWaypointMath.Point at(double dx, double dy, double dz, double yawDeg, double pitchDeg) {
		return NexoWaypointMath.project(dx, dy, dz, Math.toRadians(yawDeg), Math.toRadians(pitchDeg), FOV, W, H, EDGE);
	}

	private static void check(boolean ok, String what) {
		System.out.println((ok ? "ok   " : "FAIL ") + what);
		if (!ok) {
			failures++;
		}
	}

	private static boolean near(double a, double b) {
		return Math.abs(a - b) < 0.01;
	}

	public static void main(String[] args) {
		var ahead = at(0, 0, 10, 0, 0);
		check(ahead.onScreen() && near(ahead.x(), W / 2.0) && near(ahead.y(), H / 2.0), "straight ahead is the screen centre");

		var right = at(-3, 0, 10, 0, 0);
		var left = at(3, 0, 10, 0, 0);
		check(right.onScreen() && right.x() > W / 2.0 && near(right.y(), H / 2.0), "yaw 0: -X is to the right");
		check(left.onScreen() && left.x() < W / 2.0, "yaw 0: +X is to the left");
		check(near(right.x() - W / 2.0, W / 2.0 - left.x()), "left and right mirror about the centre");

		var up = at(0, 3, 10, 0, 0);
		var down = at(0, -3, 10, 0, 0);
		check(up.onScreen() && up.y() < H / 2.0, "above is higher on screen (smaller y)");
		check(down.onScreen() && down.y() > H / 2.0, "below is lower on screen");

		var topEdge = at(0, Math.tan(FOV / 2) * 10, 10, 0, 0);
		// Exactly on the screen's top edge is outside the EDGE margin, so it is pinned to y = EDGE.
		check(!topEdge.onScreen() && near(topEdge.y(), EDGE) && near(topEdge.x(), W / 2.0),
				"the vertical half-FOV is the screen's top edge, so it is pinned just inside it");
		var justInside = at(0, Math.tan(FOV / 2) * 10 * 0.9, 10, 0, 0);
		check(justInside.onScreen() && near(justInside.y(), H / 2.0 * (1 - 0.9)),
				"90% of the half-FOV lands 10% of the half-height from the top");

		var yaw90 = at(-10, 0, 0, 90, 0);
		check(yaw90.onScreen() && near(yaw90.x(), W / 2.0), "yaw 90 faces -X");
		var pitchDown = at(0, -10, 0, 0, 90);
		check(pitchDown.onScreen() && near(pitchDown.y(), H / 2.0), "pitch +90 looks straight down");

		var behind = at(0, 0, -10, 0, 0);
		check(!behind.onScreen() && near(behind.x(), W / 2.0) && near(behind.y(), H - EDGE), "directly behind is pinned to the bottom edge");
		var behindRight = at(-10, 0, -1, 0, 0);
		check(!behindRight.onScreen() && near(behindRight.x(), W - EDGE), "behind and to the right is pinned to the right edge");
		var behindLeft = at(10, 0, -1, 0, 0);
		check(!behindLeft.onScreen() && near(behindLeft.x(), EDGE), "behind and to the left is pinned to the left edge");
		var behindAbove = at(0, 10, -1, 0, 0);
		check(!behindAbove.onScreen() && near(behindAbove.y(), EDGE), "behind and above is pinned to the top edge");

		var farRight = at(-100, 0, 10, 0, 0);
		check(!farRight.onScreen() && near(farRight.x(), W - EDGE) && near(farRight.y(), H / 2.0),
				"in front but far to the right is pinned to the right edge at the same height");

		if (failures > 0) {
			System.out.println(failures + " failed");
			System.exit(1);
		}
		System.out.println("all passed");
	}
}
