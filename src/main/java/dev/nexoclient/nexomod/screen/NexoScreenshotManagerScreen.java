package dev.nexoclient.nexomod.screen;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
//#if >=26.4
import net.minecraft.client.gui.GuiPipeline;
//#else
import net.minecraft.client.renderer.RenderPipelines;
//#endif
import net.minecraft.network.chat.Component;

import dev.nexoclient.nexomod.util.NexoScreenshotCopy;
import dev.nexoclient.nexomod.util.NexoScreenshotMeta;
import dev.nexoclient.nexomod.util.NexoScreenshotTools;

/**
 * Browses {@code <game dir>/screenshots}: thumbnails, a full-size view, copy to the clipboard, open the
 * folder, delete (asked first), and an album, tags and note per picture. Everything is local; nothing is
 * uploaded. The notes live in {@code config/nexomod-screenshots.json} ({@link NexoScreenshotMeta}), never
 * in the PNGs.
 *
 * <p>Only files named the way vanilla names a screenshot ({@link NexoScreenshotTools#FILENAME}) are listed,
 * so delete can never reach anything else in the folder. The file list is read once when the screen opens
 * and after each delete; a screenshot taken meanwhile appears next time.
 */
public class NexoScreenshotManagerScreen extends Screen {
	/** One listed screenshot. */
	record Shot(Path path, String name, long modified, long size) {
	}

	private static final int THUMB_W = 128;
	private static final int THUMB_H = 72;
	private static final int CARD_W = THUMB_W + 8;
	private static final int CARD_H = THUMB_H + 26;
	private static final int GAP = 6;
	private static final int HEADER = 32;
	private static final int FOOTER = 66;
	private static final int BUTTONS = 6;

	private static NexoScreenshotMeta sharedMeta;

	private final Screen parent;
	private final Path dir;
	private final NexoScreenshotMeta meta;
	private final NexoShotTextures thumbs = new NexoShotTextures(256, 64);
	private List<Shot> all = List.of();
	private List<Shot> shown = List.of();
	private int selected = -1;
	private double scroll;
	private String query = "";
	private volatile String status = "";

	private EditBox search;
	private Button viewButton;
	private Button copyButton;
	private Button infoButton;
	private Button deleteButton;

	public NexoScreenshotManagerScreen(Screen parent) {
		this(parent, net.minecraft.client.Minecraft.getInstance().gameDirectory.toPath().toAbsolutePath().normalize().resolve("screenshots"),
				meta(FabricLoader.getInstance().getConfigDir().resolve("nexomod-screenshots.json")));
	}

	/** For the dev tour and tests: a folder and a notes file of their own. */
	public NexoScreenshotManagerScreen(Screen parent, Path dir, NexoScreenshotMeta meta) {
		super(Component.translatable("nexomod.shots.title"));
		this.parent = parent;
		this.dir = dir.toAbsolutePath().normalize();
		this.meta = meta;
		this.all = list(this.dir);
		this.shown = this.all;
	}

	/** The full-size view of the {@code index}-th listed screenshot, for the dev tour to open directly. */
	public Screen viewScreenFor(int index) {
		return new NexoScreenshotViewScreen(this, shown, Math.clamp(index, 0, shown.size() - 1), meta);
	}

	/** The info editor of the {@code index}-th listed screenshot, for the dev tour to open directly. */
	public Screen infoScreenFor(int index) {
		return new NexoScreenshotInfoScreen(this, meta, shown.get(Math.clamp(index, 0, shown.size() - 1)).name());
	}

	private static synchronized NexoScreenshotMeta meta(Path file) {
		if (sharedMeta == null) {
			sharedMeta = new NexoScreenshotMeta(file);
		}
		return sharedMeta;
	}

	/** The screenshots in {@code dir}, newest first. A missing or unreadable folder is an empty list. */
	static List<Shot> list(Path dir) {
		List<Shot> shots = new ArrayList<>();
		if (!Files.isDirectory(dir)) {
			return shots;
		}
		try (Stream<Path> files = Files.list(dir)) {
			files.forEach(p -> {
				String name = p.getFileName().toString();
				if (NexoScreenshotTools.FILENAME.matcher(name).matches() && Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)) {
					try {
						shots.add(new Shot(p, name, Files.getLastModifiedTime(p).toMillis(), Files.size(p)));
					} catch (IOException skipped) {
						// Vanished or unreadable between listing and stat.
					}
				}
			});
		} catch (IOException e) {
			dev.nexoclient.nexomod.NexoMod.LOGGER.warn("screenshot manager: could not list {}", dir, e);
		}
		shots.sort(Comparator.comparingLong(Shot::modified).reversed().thenComparing(Shot::name, Comparator.reverseOrder()));
		return shots;
	}

	@Override
	protected void init() {
		search = new EditBox(font, Math.min(170, width / 3), 20, Component.translatable("nexomod.shots.search"));
		search.setHint(Component.translatable("nexomod.shots.search"));
		search.setValue(query);
		search.setResponder(text -> {
			query = text;
			refilter(selectedName());
		});
		search.setPosition(width - 12 - search.getWidth(), 6);
		addRenderableWidget(search);

		int w = Math.clamp((width - 24 - (BUTTONS - 1) * 4) / BUTTONS, 40, 110);
		int x = (width - (w * BUTTONS + (BUTTONS - 1) * 4)) / 2;
		int y = height - 26;
		viewButton = button(x, y, w, "nexomod.shots.view", this::view);
		copyButton = button(x + (w + 4), y, w, "nexomod.shots.copy", this::copySelected);
		infoButton = button(x + (w + 4) * 2, y, w, "nexomod.shots.info", this::editInfo);
		deleteButton = button(x + (w + 4) * 3, y, w, "nexomod.shots.delete", this::confirmDelete);
		button(x + (w + 4) * 4, y, w, "nexomod.shots.folder", () -> NexoScreenshotTools.open(minecraft, dir));
		button(x + (w + 4) * 5, y, w, "gui.done", this::onClose);
		refilter(selectedName());
		// Every visible card, a partial row at each end, and a row to spare.
		thumbs.capacity(columns() * ((gridBottom() - gridTop()) / (CARD_H + GAP) + 3));
	}

	private Button button(int x, int y, int w, String key, Runnable action) {
		return addRenderableWidget(Button.builder(Component.translatable(key), b -> action.run()).bounds(x, y, w, 20).build());
	}

	private String selectedName() {
		return selected >= 0 && selected < shown.size() ? shown.get(selected).name() : null;
	}

	private void refilter(String keep) {
		List<Shot> next = new ArrayList<>();
		for (Shot shot : all) {
			if (query.isBlank() || meta.matches(shot.name(), query)) {
				next.add(shot);
			}
		}
		shown = next;
		selected = -1;
		for (int i = 0; i < shown.size() && keep != null; i++) {
			if (shown.get(i).name().equals(keep)) {
				selected = i;
			}
		}
		scroll = Math.clamp(scroll, 0, maxScroll());
		updateButtons();
	}

	private void updateButtons() {
		boolean any = selected >= 0;
		viewButton.active = any;
		copyButton.active = any;
		infoButton.active = any;
		deleteButton.active = any;
	}

	// ---- geometry ----

	private int columns() {
		return Math.max(1, (width - 24 + GAP) / (CARD_W + GAP));
	}

	private int gridX0() {
		return (width - (columns() * (CARD_W + GAP) - GAP)) / 2;
	}

	private int gridTop() {
		return HEADER;
	}

	private int gridBottom() {
		return height - FOOTER;
	}

	private int maxScroll() {
		int rows = (shown.size() + columns() - 1) / columns();
		return Math.max(0, rows * (CARD_H + GAP) + 4 - (gridBottom() - gridTop()));
	}

	private int cardX(int index) {
		return gridX0() + (index % columns()) * (CARD_W + GAP);
	}

	private int cardY(int index) {
		return gridTop() + 4 + (index / columns()) * (CARD_H + GAP) - (int) scroll;
	}

	/** The card under the pointer, or -1. */
	private int cardAt(double mx, double my) {
		if (my < gridTop() || my >= gridBottom()) {
			return -1;
		}
		for (int i = 0; i < shown.size(); i++) {
			int x = cardX(i);
			int y = cardY(i);
			if (mx >= x && mx < x + CARD_W && my >= y && my < y + CARD_H) {
				return i;
			}
		}
		return -1;
	}

	// ---- drawing ----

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
		thumbs.nextFrame();
		Font font = this.font;
		g.text(font, Component.translatable("nexomod.shots.title.count", shown.size())
				.withStyle(style -> style.withColor(NexoStyle.TEXT_PRIMARY).withBold(true)), 12, 12, NexoStyle.TEXT_PRIMARY);

		g.enableScissor(0, gridTop(), width, gridBottom());
		if (shown.isEmpty()) {
			g.centeredText(font, Component.translatable(all.isEmpty() ? "nexomod.shots.empty" : "nexomod.shots.noMatch"),
					width / 2, gridTop() + (gridBottom() - gridTop()) / 2 - 4, NexoStyle.MUTED);
		}
		int hover = cardAt(mouseX, mouseY);
		for (int i = 0; i < shown.size(); i++) {
			int x = cardX(i);
			int y = cardY(i);
			if (y + CARD_H < gridTop() || y > gridBottom()) {
				continue;
			}
			drawCard(g, shown.get(i), x, y, i == selected, i == hover);
		}
		g.disableScissor();
		drawInfo(g);
	}

	private void drawCard(GuiGraphicsExtractor g, Shot shot, int x, int y, boolean isSelected, boolean hovered) {
		int border = isSelected ? NexoStyle.ACCENT : hovered ? NexoStyle.mix(NexoStyle.LINE, NexoStyle.ACCENT, 0.6F) : NexoStyle.LINE;
		NexoShapes.outlined(g, x, y, x + CARD_W, y + CARD_H, NexoStyle.RAISED, border, 4);
		int tx = x + 4;
		int ty = y + 4;
		g.fill(tx, ty, tx + THUMB_W, ty + THUMB_H, NexoStyle.INK);
		NexoShotTextures.Tex tex = thumbs.get(shot.path());
		if (tex != null) {
			double scale = Math.min((double) THUMB_W / tex.width(), (double) THUMB_H / tex.height());
			int dw = Math.max(1, (int) (tex.width() * scale));
			int dh = Math.max(1, (int) (tex.height() * scale));
//#if >=26.4
			g.blit(GuiPipeline.TEXTURED, tex.id(), tx + (THUMB_W - dw) / 2, ty + (THUMB_H - dh) / 2,
//#else
			g.blit(RenderPipelines.GUI_TEXTURED, tex.id(), tx + (THUMB_W - dw) / 2, ty + (THUMB_H - dh) / 2,
//#endif
					0F, 0F, dw, dh, tex.width(), tex.height(), tex.width(), tex.height());
		} else if (thumbs.failed(shot.path())) {
			g.centeredText(font, Component.translatable("nexomod.shots.failed"), tx + THUMB_W / 2, ty + THUMB_H / 2 - 4, NexoStyle.MUTED);
		}
		NexoScreenshotMeta.Info info = meta.get(shot.name());
		g.text(font, font.plainSubstrByWidth(label(shot.name()), THUMB_W), tx, y + THUMB_H + 8, NexoStyle.TEXT_PRIMARY);
		String sub = info.album().isEmpty() ? String.join(" ", info.tags().stream().map(t -> "#" + t).toList())
				: info.album() + (info.tags().isEmpty() ? "" : "  #" + String.join(" #", info.tags()));
		if (!sub.isEmpty()) {
			g.text(font, font.plainSubstrByWidth(sub, THUMB_W), tx, y + THUMB_H + 17, NexoStyle.MUTED);
		}
	}

	/** {@code 2026-11-28_12.00.00.png} reads better as {@code 2026-11-28 12:00:00}. */
	static String label(String fileName) {
		String stem = fileName.substring(0, fileName.length() - 4);
		return stem.length() >= 19 ? stem.substring(0, 10) + " " + stem.substring(11, 19).replace('.', ':') + stem.substring(19) : stem;
	}

	private void drawInfo(GuiGraphicsExtractor g) {
		int y = height - FOOTER + 6;
		int max = width - 24;
		String note = status;
		if (!note.isEmpty()) {
			g.text(font, font.plainSubstrByWidth(note, max), 12, y + 12, NexoStyle.ACCENT);
		}
		Shot shot = selected >= 0 && selected < shown.size() ? shown.get(selected) : null;
		if (shot == null) {
			return;
		}
		g.text(font, font.plainSubstrByWidth(label(shot.name()) + "   " + size(shot.size()), max), 12, y, NexoStyle.TEXT_PRIMARY);
		NexoScreenshotMeta.Info info = meta.get(shot.name());
		if (note.isEmpty() && !info.note().isEmpty()) {
			g.text(font, font.plainSubstrByWidth(info.note().replace('\n', ' '), max), 12, y + 12, NexoStyle.TEXT_SECONDARY);
		}
	}

	static String size(long bytes) {
		return bytes >= 1 << 20 ? String.format(java.util.Locale.ROOT, "%.1f MB", bytes / 1048576.0) : Math.max(1, bytes / 1024) + " KB";
	}

	// ---- input ----

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (super.mouseClicked(event, doubleClick)) {
			return true;
		}
		int index = event.button() == 0 ? cardAt(event.x(), event.y()) : -1;
		if (index < 0) {
			return false;
		}
		select(index);
		if (doubleClick) {
			view();
		}
		return true;
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		scroll = Math.clamp(scroll - scrollY * (CARD_H + GAP) / 2, 0, maxScroll());
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		// Before the focus navigation the arrows would otherwise trigger; not while typing in the search box.
		if (!search.isFocused() && !shown.isEmpty()) {
			int cols = columns();
			int key = InputConstants.getKey(event).getValue();
			int next = switch (key) {
				case InputConstants.KEY_LEFT -> Math.max(0, selected - 1);
				case InputConstants.KEY_RIGHT -> Math.min(shown.size() - 1, selected + 1);
				case InputConstants.KEY_UP -> selected < 0 ? 0 : Math.max(0, selected - cols);
				case InputConstants.KEY_DOWN -> selected < 0 ? 0 : Math.min(shown.size() - 1, selected + cols);
				default -> -1;
			};
			if (next >= 0) {
				select(next);
				return true;
			}
			if (selected >= 0 && (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER)) {
				view();
				return true;
			}
			if (selected >= 0 && key == InputConstants.KEY_DELETE) {
				confirmDelete();
				return true;
			}
		}
		return super.keyPressed(event);
	}

	void select(int index) {
		selected = Math.clamp(index, -1, shown.size() - 1);
		status = "";
		if (selected >= 0) {
			// Scrolled just far enough that the card is whole.
			int top = cardY(selected);
			if (top < gridTop()) {
				scroll = Math.clamp(scroll + top - gridTop() - 4, 0, maxScroll());
			} else if (top + CARD_H > gridBottom()) {
				scroll = Math.clamp(scroll + top + CARD_H - gridBottom() + 4, 0, maxScroll());
			}
		}
		updateButtons();
	}

	// ---- actions ----

	private Shot current() {
		return selected >= 0 && selected < shown.size() ? shown.get(selected) : null;
	}

	private void view() {
		if (current() != null) {
			minecraft.gui.setScreen(new NexoScreenshotViewScreen(this, shown, selected, meta));
		}
	}

	private void copySelected() {
		Shot shot = current();
		if (shot != null) {
			status = Component.translatable("nexomod.shots.copying").getString();
			NexoScreenshotCopy.copyFile(shot.path(), text -> minecraft.execute(() -> status = text));
		}
	}

	private void editInfo() {
		Shot shot = current();
		if (shot != null) {
			minecraft.gui.setScreen(new NexoScreenshotInfoScreen(this, meta, shot.name()));
		}
	}

	private void confirmDelete() {
		Shot shot = current();
		if (shot == null) {
			return;
		}
		minecraft.gui.setScreen(new ConfirmScreen(
				confirmed -> {
					if (confirmed) {
						delete(shot);
					}
					minecraft.gui.setScreen(this);
				},
				Component.translatable("nexomod.shots.delete.title"),
				Component.translatable("nexomod.shots.delete.confirm", label(shot.name()))));
	}

	/** Deletes one listed screenshot: only a file of the screenshots folder that still has a screenshot's name. */
	private void delete(Shot shot) {
		Path path = shot.path();
		if (!dir.equals(path.getParent()) || !NexoScreenshotTools.FILENAME.matcher(path.getFileName().toString()).matches()
				|| !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
			status = Component.translatable("nexomod.shots.delete.refused").getString();
			return;
		}
		try {
			Files.delete(path);
		} catch (IOException e) {
			status = Component.translatable("nexomod.shots.delete.failed", String.valueOf(e.getMessage())).getString();
			return;
		}
		meta.remove(shot.name());
		thumbs.drop(path);
		all = new ArrayList<>(all);
		all.remove(shot);
		int at = selected;
		refilter(null);
		select(Math.min(at, shown.size() - 1));
		status = Component.translatable("nexomod.shots.delete.done").getString();
	}

	@Override
	public void onClose() {
		minecraft.gui.setScreen(parent);
	}

	/** Also runs when the viewer, info editor or a confirm opens over this screen, and on a disconnect. */
	@Override
	public void removed() {
		thumbs.release();
		super.removed();
	}
}
