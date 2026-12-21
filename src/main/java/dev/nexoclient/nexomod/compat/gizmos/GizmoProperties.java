//#only <1.21.11
package dev.nexoclient.nexomod.compat.gizmos;

public final class GizmoProperties {
	static final GizmoProperties NONE = new GizmoProperties();

	private GizmoProperties() {}

	public GizmoProperties setAlwaysOnTop() { return this; }
}
