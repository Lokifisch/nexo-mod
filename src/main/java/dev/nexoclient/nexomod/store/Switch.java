package dev.nexoclient.nexomod.store;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;

import dev.nexoclient.nexomod.screen.NexoShapes;
import dev.nexoclient.nexomod.screen.NexoStyle;

/** An on/off pill, in the look of the module menu's switches. */
final class Switch extends AbstractButton {
	static final int WIDTH = 30;
	static final int HEIGHT = 16;

	private final boolean on;
	private final Runnable flip;

	Switch(int x, int y, Component name, boolean on, Runnable flip) {
		super(x, y, WIDTH, HEIGHT, Component.empty().append(name).append(": ").append(Component.translatable(on ? "options.on" : "options.off")));
		this.on = on;
		this.flip = flip;
	}

	@Override
	public void onPress(InputWithModifiers input) {
		flip.run();
	}

	@Override
	protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		int x = getX(), y = getY();
		// Lightness differs as well as hue, so on and off read without colour.
		int track = on ? NexoStyle.mix(NexoStyle.INK, NexoStyle.ACCENT, 0.45F) : NexoStyle.FIELD;
		int edge = isHoveredOrFocused() ? NexoStyle.TEXT_PRIMARY : on ? NexoStyle.ACCENT : NexoStyle.CONTROL;
		NexoShapes.outlined(graphics, x, y, x + WIDTH, y + HEIGHT, track, edge, HEIGHT / 2);
		int size = HEIGHT - 6;
		int knob = on ? x + WIDTH - 3 - size : x + 3;
		NexoShapes.fillRounded(graphics, knob, y + 3, knob + size, y + 3 + size, on ? 0xFFFFFFFF : NexoStyle.MUTED, size / 2);
		if (!active) graphics.fill(x, y, x + WIDTH, y + HEIGHT, NexoStyle.fade(NexoStyle.INK, 0.6F));
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		defaultButtonNarrationText(output);
	}
}
