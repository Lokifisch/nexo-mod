//#only <1.21.11
package dev.nexoclient.nexomod.compat.gizmos;

public final class TextGizmo {
	private TextGizmo() {}

	public static final class Style {
		public static final float DEFAULT_SCALE = 0.32F;

		private Style() {}

		public static Style forColorAndCentered(int argb) { return new Style(); }
		public Style withScale(float scale) { return this; }
	}
}
