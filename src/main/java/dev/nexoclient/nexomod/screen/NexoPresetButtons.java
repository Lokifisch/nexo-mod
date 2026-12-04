package dev.nexoclient.nexomod.screen;

import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

import net.minecraft.network.chat.Component;

/** The "Preset: X" button every module screen with a {@link NexoPresets.Table} shows. */
final class NexoPresetButtons {
	private NexoPresetButtons() {
	}

	/** "Preset: Classic", or "Preset: Custom" the moment a knob stops matching; read live, so a slider edit shows at once. */
	static Component label(NexoPresets.Table table, int index) {
		return Component.translatable("nexomod.preset.label",
				index < 0 ? Component.translatable("nexomod.preset.custom") : Component.translatable(table.langKey(index)));
	}

	/**
	 * A button that applies the next preset. {@code current} reads the live match (-1 for Custom),
	 * {@code apply} writes a preset's knobs, {@code after} rebuilds the screen so its sliders show them.
	 */
	static NexoButton create(NexoPresets.Table table, IntSupplier current, IntConsumer apply, Runnable after, int width) {
		return NexoButton.builder(label(table, current.getAsInt()), () -> {
					apply.accept(table.next(current.getAsInt()));
					after.run();
				})
				.liveLabel(() -> label(table, current.getAsInt()))
				.size(width, 20)
				.build();
	}
}
