//#only <1.21.11
package dev.nexoclient.nexomod.compat;

import java.util.function.Function;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.network.chat.Component;

/** Before 1.21.11 a CycleButton builder takes its first value from withInitialValue, not the factory. */
public final class NexoCycle {
	private NexoCycle() {}

	public static <T> CycleButton.Builder<T> builder(Function<T, Component> label, T initial) {
		return CycleButton .<T>builder(label).withInitialValue(initial);
	}

	public static CycleButton.Builder<Boolean> booleanBuilder(Component on, Component off, boolean initial) {
		// The space before the dot keeps the build rewrite of CycleButton calls off these lines.
		return CycleButton .booleanBuilder(on, off).withInitialValue(initial);
	}
}
