package dev.nexoclient.nexomod.hud;

/**
 * Where a point in the world lands on the screen, from the player's own view.
 * No Minecraft imports on purpose, so {@code tools/waypoint-check} can run it
 * with plain {@code javac}: every way of getting a sign wrong here puts the
 * marker mirrored or upside down, which is hard to see in review and easy to
 * mistake for "the FOV is off" in game.
 *
 * <p>Minecraft's convention: yaw 0 faces +Z, and the player's right hand then
 * points to -X; positive pitch looks down. The offset to the point is split into
 * the view's right, up and forward axes, and divided by the forward distance and
 * the half-FOV tangent. The FOV is vertical, as Minecraft's is.
 */
final class NexoWaypointMath {
	private NexoWaypointMath() {
	}

	/** A screen position, and whether it is where the point truly is rather than pinned to an edge. */
	record Point(double x, double y, boolean onScreen) {
	}

	/**
	 * @param dx,dy,dz offset from the eye to the point, in blocks
	 * @param yaw      view yaw in radians
	 * @param pitch    view pitch in radians
	 * @param fov      vertical field of view in radians
	 * @param edge     how far in from the screen edge a pinned marker sits, in pixels
	 */
	static Point project(double dx, double dy, double dz, double yaw, double pitch, double fov, int width, int height,
			int edge) {
		double fx = -Math.sin(yaw) * Math.cos(pitch);
		double fy = -Math.sin(pitch);
		double fz = Math.cos(yaw) * Math.cos(pitch);
		double rx = -Math.cos(yaw);
		double rz = -Math.sin(yaw);
		// up = right x forward (right has no vertical part)
		double ux = -rz * fy;
		double uy = rz * fx - rx * fz;
		double uz = rx * fy;

		double camX = dx * rx + dz * rz;
		double camY = dx * ux + dy * uy + dz * uz;
		double camZ = dx * fx + dy * fy + dz * fz;

		double tanY = Math.tan(fov / 2.0);
		double tanX = tanY * width / (double) height;
		double cx = width / 2.0;
		double cy = height / 2.0;

		// Direction on screen, used when the point has to be pinned to the edge.
		double vx;
		double vy;
		if (camZ > 0.05) {
			double sx = cx + (camX / (camZ * tanX)) * cx;
			double sy = cy - (camY / (camZ * tanY)) * cy;
			if (sx >= edge && sx <= width - edge && sy >= edge && sy <= height - edge) {
				return new Point(sx, sy, true);
			}
			vx = sx - cx;
			vy = sy - cy;
		} else {
			// Behind the view: which side it is on is still camX / camY.
			vx = camX;
			vy = -camY;
		}
		if (Math.hypot(vx, vy) < 1.0E-6) {
			vx = 0;
			vy = 1;
		}
		double t = Math.min((cx - edge) / Math.max(Math.abs(vx), 1.0E-6), (cy - edge) / Math.max(Math.abs(vy), 1.0E-6));
		return new Point(cx + vx * t, cy + vy * t, false);
	}
}
