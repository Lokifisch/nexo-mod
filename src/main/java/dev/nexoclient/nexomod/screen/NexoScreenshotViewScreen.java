package dev.nexoclient.nexomod.screen;

import java.util.List;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
//#if >=26.4
import net.minecraft.client.gui.GuiPipeline;
//#else
import net.minecraft.client.renderer.RenderPipelines;
//#endif
import net.minecraft.network.chat.Component;

import dev.nexoclient.nexomod.util.NexoScreenshotCopy;
import dev.nexoclient.nexomod.util.NexoScreenshotMeta;

/** One screenshot at the largest size that fits, with the manager's list to step through (arrow keys or the buttons). */
class NexoScreenshotViewScreen extends Screen {
	private static final int HEADER = 30;
	private static final int FOOTER = 52;

	private final NexoScreenshotManagerScreen manager;
	private final List<NexoScreenshotManagerScreen.Shot> shots;
	private final NexoScreenshotMeta meta;
	/** Large, and only a few: the one shown and the one just left. */
	private final NexoShotTextures textures = new NexoShotTextures(2048, 3);
	private int index;
	private volatile String status = "";

	NexoScreenshotViewScreen(NexoScreenshotManagerScreen manager, List<NexoScreenshotManagerScreen.Shot> shots, int index,
			NexoScreenshotMeta meta) {
		super(Component.translatable("nexomod.shots.title"));
		this.manager = manager;
		this.shots = shots;
		this.index = index;
		this.meta = meta;
	}

	@Override
	protected void init() {
		int w = Math.clamp((width - 24 - 3 * 4) / 4, 40, 100);
		int x = (width - (w * 4 + 12)) / 2;
		int y = height - 26;
		addRenderableWidget(Button.builder(Component.translatable("nexomod.shots.prev"), b -> step(-1)).bounds(x, y, w, 20).build());
		addRenderableWidget(Button.builder(Component.translatable("nexomod.shots.next"), b -> step(1)).bounds(x + w + 4, y, w, 20).build());
		addRenderableWidget(Button.builder(Component.translatable("nexomod.shots.copy"), b -> copy()).bounds(x + (w + 4) * 2, y, w, 20).build());
		addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose()).bounds(x + (w + 4) * 3, y, w, 20).build());
	}

	private NexoScreenshotManagerScreen.Shot shot() {
		return shots.get(index);
	}

	private void step(int by) {
		index = Math.floorMod(index + by, shots.size());
		status = "";
	}

	private void copy() {
		status = Component.translatable("nexomod.shots.copying").getString();
		NexoScreenshotCopy.copyFile(shot().path(), text -> minecraft.execute(() -> status = text));
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (InputConstants.getKey(event).getValue() == InputConstants.KEY_LEFT) {
			step(-1);
			return true;
		}
		if (InputConstants.getKey(event).getValue() == InputConstants.KEY_RIGHT) {
			step(1);
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
//#if >=26.4
	public void extractRenderState(GuiGraphicsExtractor g) {
		final int mouseX = g.mouseX(), mouseY = g.mouseY();
		final float partialTick = g.partialTicks();
		super.extractRenderState(g);
//#else
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		super.extractRenderState(g, mouseX, mouseY, partialTick);
//#endif
		textures.nextFrame();
		NexoScreenshotManagerScreen.Shot shot = shot();
		g.centeredText(font, Component.literal(NexoScreenshotManagerScreen.label(shot.name()) + "   " + (index + 1) + " / " + shots.size()),
				width / 2, 10, NexoStyle.TEXT_PRIMARY);

		int boxW = width - 24;
		int boxH = height - HEADER - FOOTER;
		g.fill(12, HEADER, 12 + boxW, HEADER + boxH, NexoStyle.INK);
		NexoShotTextures.Tex tex = textures.get(shot.path());
		if (tex == null) {
			g.centeredText(font, Component.translatable(textures.failed(shot.path()) ? "nexomod.shots.failed" : "nexomod.shots.loading"), width / 2, HEADER + boxH / 2 - 4, NexoStyle.MUTED);
		} else {
			double scale = Math.min((double) boxW / tex.width(), (double) boxH / tex.height());
			int dw = Math.max(1, (int) (tex.width() * scale));
			int dh = Math.max(1, (int) (tex.height() * scale));
//#if >=26.4
			g.blit(GuiPipeline.TEXTURED, tex.id(), 12 + (boxW - dw) / 2, HEADER + (boxH - dh) / 2,
//#else
			g.blit(RenderPipelines.GUI_TEXTURED, tex.id(), 12 + (boxW - dw) / 2, HEADER + (boxH - dh) / 2,
//#endif
					0F, 0F, dw, dh, tex.width(), tex.height(), tex.width(), tex.height());
		}

		NexoScreenshotMeta.Info info = meta.get(shot.name());
		String line = status;
		if (line.isEmpty()) {
			line = (info.album().isEmpty() ? "" : info.album() + "  ")
					+ String.join(" ", info.tags().stream().map(t -> "#" + t).toList())
					+ (info.note().isEmpty() ? "" : "  " + info.note().replace('\n', ' '));
		}
		g.centeredText(font, font.plainSubstrByWidth(line.strip(), width - 24), width / 2, height - FOOTER + 8,
				status.isEmpty() ? NexoStyle.TEXT_SECONDARY : NexoStyle.ACCENT);
	}

	@Override
	public void onClose() {
		manager.select(index);
		minecraft.gui.setScreen(manager);
	}

	@Override
	public void removed() {
		textures.release();
		super.removed();
	}
}
