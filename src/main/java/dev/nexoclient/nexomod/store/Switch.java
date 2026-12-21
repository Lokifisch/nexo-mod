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
//#if >=26.4
	/** Where each knob is, 0 to 1, and when it was drawn. By name: rows are rebuilt on every change. */
	private static final java.util.Map<String, float[]> KNOBS = new java.util.HashMap<>();
//#endif

	private final boolean on;
//#if >=26.4
	private final String key;
//#endif
	private final Runnable flip;

	Switch(int x, int y, Component name, boolean on, Runnable flip) {
		super(x, y, WIDTH, HEIGHT, Component.empty().append(name).append(": ").append(Component.translatable(on ? "options.on" : "options.off")));
		this.on = on;
//#if >=26.4
		this.key = name.getString();
//#endif
		this.flip = flip;
	}

	@Override
	public void onPress(InputWithModifiers input) {
		flip.run();
	}

	@Override
//#if >=26.4
	protected void extractContents(GuiGraphicsExtractor graphics) {
		final int mouseX = graphics.mouseX(), mouseY = graphics.mouseY();
		final float partialTick = graphics.partialTicks();
//#else
	protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
//#endif
		int x = getX(), y = getY();
		// Lightness differs as well as hue, so on and off read without colour.
		int track = on ? NexoStyle.mix(NexoStyle.INK, NexoStyle.ACCENT, 0.45F) : NexoStyle.FIELD;
//#if >=26.4
		int edge = (isHovered() || isFocused()) ? NexoStyle.TEXT_PRIMARY : on ? NexoStyle.ACCENT : NexoStyle.CONTROL;
//#else
		int edge = isHoveredOrFocused() ? NexoStyle.TEXT_PRIMARY : on ? NexoStyle.ACCENT : NexoStyle.CONTROL;
//#endif
		NexoShapes.outlined(graphics, x, y, x + WIDTH, y + HEIGHT, track, edge, HEIGHT / 2);
		int size = HEIGHT - 6;
//#if >=26.4
		long now = System.currentTimeMillis();
		float[] at = KNOBS.computeIfAbsent(key, k -> new float[] {on ? 1 : 0, now % 100_000});
		float step = Math.min(1F, Math.max(0F, (now % 100_000 - at[1]) / 120F));
		at[0] = on ? Math.min(1F, at[0] + step) : Math.max(0F, at[0] - step);
		at[1] = now % 100_000;
		int knob = x + 3 + Math.round((WIDTH - 6 - size) * at[0]);
//#else
		int knob = on ? x + WIDTH - 3 - size : x + 3;
//#endif
		NexoShapes.fillRounded(graphics, knob, y + 3, knob + size, y + 3 + size, on ? 0xFFFFFFFF : NexoStyle.MUTED, size / 2);
		if (!active) graphics.fill(x, y, x + WIDTH, y + HEIGHT, NexoStyle.fade(NexoStyle.INK, 0.6F));
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		defaultButtonNarrationText(output);
	}
}
