//#only <1.21.11
package dev.nexoclient.nexomod.compat.gizmos;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Before 1.21.11 there is no gizmo system; these calls draw nothing (see docs/PORTING.md). */
public final class Gizmos {
	private Gizmos() {}

	public static GizmoProperties line(Vec3 from, Vec3 to, int argb) { return GizmoProperties.NONE; }
	public static GizmoProperties line(Vec3 from, Vec3 to, int argb, float width) { return GizmoProperties.NONE; }
	public static GizmoProperties rect(Vec3 a, Vec3 b, Vec3 c, Vec3 d, GizmoStyle style) { return GizmoProperties.NONE; }
	public static GizmoProperties cuboid(AABB box, GizmoStyle style) { return GizmoProperties.NONE; }
	public static GizmoProperties cuboid(BlockPos pos, GizmoStyle style) { return GizmoProperties.NONE; }
	public static GizmoProperties billboardText(String text, Vec3 at, TextGizmo.Style style) { return GizmoProperties.NONE; }
}
