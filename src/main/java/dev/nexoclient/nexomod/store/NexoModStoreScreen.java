package dev.nexoclient.nexomod.store;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
//#if >=26.4
import net.minecraft.client.gui.GuiPipeline;
//#else
import net.minecraft.client.renderer.RenderPipelines;
//#endif
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import dev.nexoclient.nexomod.NexoMod;
import dev.nexoclient.nexomod.hotload.HotLoader;
import dev.nexoclient.nexomod.screen.NexoShapes;
import dev.nexoclient.nexomod.screen.NexoStyle;

/**
 * The mod manager: a rail with the installed mods, the Modrinth store and adding files.
 * Opened with H or /nexomods. Jars dropped on the window are offered on every page.
 */
public final class NexoModStoreScreen extends Screen {
	private static final int RAIL = 48;
	private static final int ROW = 26;
	private static final int CARD = 68;
	private static final int GAP = 4;
	private static final int SETTINGS = 54;
//#if >=26.4
	private static final int STAR = 16;
	private static final int GOLD = 0xFFFFC83C;
	private static final int CLIENT_SIDE = 0xFF38BDF8;
	private static final int SERVER_SIDE = 0xFFFB923C;
	private static final long FADE_MS = 180;
	/** When this page or filter was last opened, for the fade in. */
	private long shownAt;
	/** Where a row's controls start, counted back from {@link #right()}. */
	private static final int STAR_END = Switch.WIDTH + 10 + STAR;
	private static final int SETTINGS_END = STAR_END + 4 + SETTINGS;
//#endif
	/** Files asked about at once; more would not fit the dialog. */
	private static final int MAX_FILES = 5;

	private enum Page {
		MODS, STORE, ADD
	}

	private enum Filter {
		ALL, ON, OFF
	}

	private static final java.util.Set<java.nio.file.Path> removed = new java.util.HashSet<>();
	private final Screen parent;
	private Page page = Page.MODS;
	private Filter filter = Filter.ALL;
	private String installedQuery = "";
	private String storeQuery = "";
	private String path = "";
	private List<Installed.Mod> installed = List.of();
	private java.util.Map<String, java.util.function.Function<Screen, Screen>> configs;
	private List<Modrinth.Hit> hits;
	private Component status = Component.empty();
	private int offset;
	private int search;
	private EditBox box;
	private final List<AbstractWidget> rowWidgets = new ArrayList<>();
	/** The right-click menu: its mod and corner, or null. */
	private Installed.Mod menu;
	private int menuX;
	private int menuY;

	private NexoModStoreScreen(Screen parent) {
		super(Component.translatable("nexomod.store.title"));
		this.parent = parent;
	}

	public static void register() {
		KeyMapping key = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.nexomod.modStore",
				InputConstants.Type.KEYBOARD, InputConstants.KEY_H, KeyMapping.Category.MISC));
		boolean[] command = new boolean[1];
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			boolean pressed = command[0];
			command[0] = false;
			while (key.consumeClick()) pressed = true;
			if (pressed && client.gui.screen() == null) client.gui.setScreen(new NexoModStoreScreen(null));
		});
		// Key mappings do not fire while a screen is open, so the title screen listens for itself.
		ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
			if (screen instanceof TitleScreen) {
				ScreenKeyboardEvents.afterKeyPress(screen).register((title, event) -> {
					if (key.matches(event)) client.gui.setScreen(new NexoModStoreScreen(title));
				});
			}
		});
		// Opened on the next tick: the chat screen is still closing while the command runs.
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) -> dispatcher.register(
				ClientCommands.literal("nexomods").executes(ctx -> {
					command[0] = true;
					return 1;
				})));
	}

	private int left() {
		return RAIL + 10;
	}

	private int right() {
		return width - 10;
	}

	private int top() {
		return switch (page) {
			case MODS -> 66;
			case STORE -> 34;
			case ADD -> 34;
		};
	}

	private int step() {
		return page == Page.STORE ? CARD + GAP : ROW;
	}

	private int columns() {
		return page == Page.STORE ? Math.max(1, (right() - left() + GAP) / 160) : 1;
	}

	private int rows() {
		return Math.max(1, (height - top() - 16) / step());
	}

	private int cardWidth() {
		return (right() - left() - (columns() - 1) * GAP) / columns();
	}

	private int count() {
		return page == Page.MODS ? shownMods().size() : page == Page.STORE && hits != null ? hits.size() : 0;
	}

	private int maxOffset() {
		return Math.max(0, (count() + columns() - 1) / columns() - rows());
	}

	@Override
	protected void init() {
		rowWidgets.clear();
		menu = null;
		installed = visible();
		// Only the ones that really make a screen get a button; making one has no effect until it is shown.
		if (configs == null) {
			java.util.Map<String, java.util.function.Function<Screen, Screen>> usable = new java.util.HashMap<>(ConfigScreens.find());
			usable.keySet().retainAll(installed.stream().filter(Installed.Mod::loaded).map(Installed.Mod::id).toList());
			usable.values().removeIf(open -> open.apply(this) == null);
			configs = usable;
		}
		int y = 6;
		for (Page each : Page.values()) {
			addRenderableWidget(new Tab(2, y, RAIL - 4, 24, label(each), page == each, () -> open(each)));
			y += 26;
		}
		addRenderableWidget(new Tab(2, height - 28, RAIL - 4, 22, Component.translatable("gui.done"), false, this::onClose));
		switch (page) {
			case MODS -> {
				int w = Math.min(150, (right() - left()) / 2);
				box = field(right() - w, 8, w, "nexomod.store.filter", installedQuery, text -> {
					installedQuery = text;
					offset = 0;
					layoutRows();
				});
				int x = left();
				for (Filter each : Filter.values()) {
					Component name = Component.translatable("nexomod.store.filter." + each.name().toLowerCase(Locale.ROOT));
					int tab = font.width(name) + 18;
					addRenderableWidget(new Tab(x, 44, tab, 18, name, filter == each, () -> {
						filter = each;
//#if >=26.4
						shownAt = System.currentTimeMillis();
//#endif
						offset = 0;
						rebuildWidgets();
					}));
					x += tab;
				}
			}
			case STORE -> {
				box = field(left(), 8, Math.min(220, right() - left() - 68), "nexomod.store.search", storeQuery, text -> storeQuery = text);
				addRenderableWidget(Button.builder(Component.translatable("nexomod.store.searchButton"), b -> search())
						.bounds(box.getX() + box.getWidth() + 4, 8, 60, 20).build());
				if (hits == null && search == 0) search();
			}
			case ADD -> {
				box = field(left(), height - 60, right() - left() - 64, "nexomod.store.path", path, text -> path = text);
				box.setMaxLength(1024);
				box.setValue(path);
				addRenderableWidget(Button.builder(Component.translatable("nexomod.store.addButton"), b -> addPath())
						.bounds(right() - 60, height - 60, 60, 20).build());
				addRenderableWidget(Button.builder(Component.translatable("nexomod.store.folder"),
						b -> dev.nexoclient.nexomod.util.NexoScreenshotTools.open(minecraft, Installed.folder()))
						.bounds(left(), height - 36, 120, 20).build());
			}
		}
		layoutRows();
	}

	private EditBox field(int x, int y, int w, String key, String value, java.util.function.Consumer<String> changed) {
		Component hint = Component.translatable(key);
		EditBox edit = new EditBox(font, x, y, w, 20, hint);
		edit.setHint(hint);
		edit.setMaxLength(100);
		edit.setValue(value);
		edit.setResponder(changed);
		return addRenderableWidget(edit);
	}

	private static Component label(Page page) {
		return Component.translatable("nexomod.store.page." + page.name().toLowerCase(Locale.ROOT));
	}

	private void open(Page next) {
		page = next;
//#if >=26.4
		shownAt = System.currentTimeMillis();
//#endif
		offset = 0;
		status = Component.empty();
		rebuildWidgets();
	}

	@Override
	public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
		if (menu != null && InputConstants.getKey(event).getValue() == InputConstants.KEY_ESCAPE) {
			menu = null;
			return true;
		}
		if (box != null && box.isFocused() && InputConstants.getKey(event).getValue() == InputConstants.KEY_RETURN) {
			if (page == Page.STORE) search();
			if (page == Page.ADD) addPath();
			return true;
		}
		return super.keyPressed(event);
	}

	private List<Installed.Mod> shownMods() {
		String needle = installedQuery.trim().toLowerCase(Locale.ROOT);
		return installed.stream()
				.filter(m -> filter == Filter.ALL || m.on() == (filter == Filter.ON))
				.filter(m -> m.name().toLowerCase(Locale.ROOT).contains(needle) || m.id().contains(needle))
//#if >=26.4
				// Starred first; the list is already by name and the sort keeps that.
				.sorted(java.util.Comparator.comparing(m -> !Favorites.ids().contains(m.id())))
//#endif
				.toList();
	}

	/** Only the row buttons are replaced, so the search box keeps its focus while typing. */
	private void layoutRows() {
		rowWidgets.forEach(this::removeWidget);
		rowWidgets.clear();
		menu = null;
		offset = Math.clamp(offset, 0, maxOffset());
		if (page == Page.MODS) {
			List<Installed.Mod> mods = shownMods();
			for (int i = offset; i < Math.min(mods.size(), offset + rows()); i++) {
				Installed.Mod mod = mods.get(i);
				Switch flip = new Switch(right() - Switch.WIDTH - 6, top() + (i - offset) * ROW + 4, Component.literal(mod.name()),
						mod.on(), () -> toggle(mod));
				flip.active = !mod.fixed();
				rowWidgets.add(addRenderableWidget(flip));
//#if >=26.4
				rowWidgets.add(addRenderableWidget(new Star(right() - STAR_END, top() + (i - offset) * ROW + 4,
						Favorites.ids().contains(mod.id()), Component.literal(mod.name()), () -> favorite(mod))));
//#endif
				var config = configs.get(mod.id());
				if (config != null && mod.loaded() && mod.on()) {
					rowWidgets.add(addRenderableWidget(Button.builder(Component.translatable("nexomod.store.settings"), b -> {
						Screen made = config.apply(this);
						if (made != null) minecraft.gui.setScreen(made);
						else status = Component.translatable("nexomod.store.toggleFailed");
//#if >=26.4
					}).bounds(right() - SETTINGS_END, top() + (i - offset) * ROW + 4, SETTINGS, 16).build()));
//#else
					}).bounds(right() - Switch.WIDTH - SETTINGS - 12, top() + (i - offset) * ROW + 4, SETTINGS, 16).build()));
//#endif
				}
			}
		} else if (page == Page.STORE && hits != null) {
			for (int i = offset * columns(); i < Math.min(hits.size(), (offset + rows()) * columns()); i++) {
				Modrinth.Hit hit = hits.get(i);
				int x = left() + (i % columns()) * (cardWidth() + GAP);
				int y = top() + (i / columns() - offset) * step();
				boolean have = installed.stream().anyMatch(m -> m.id().equals(hit.slug()));
				Button install = Button.builder(Component.translatable(have ? "nexomod.store.have" : "nexomod.store.install"), b -> plan(hit))
						.bounds(x + cardWidth() - 62, y + CARD - 20, 58, 16).build();
				install.active = !have;
				rowWidgets.add(addRenderableWidget(install));
			}
		}
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		int before = offset;
		offset = Math.clamp(offset - (int) Math.signum(scrollY), 0, maxOffset());
		if (offset != before) layoutRows();
		return true;
	}

//#if >=26.4
	private void favorite(Installed.Mod mod) {
		Favorites.toggle(mod.id());
		layoutRows();
	}

//#endif
	private Component[] menuLines() {
		return new Component[] {Component.translatable(menu.on() ? "nexomod.store.turnOff" : "nexomod.store.turnOn"),
//#if >=26.4
				Component.translatable(Favorites.ids().contains(menu.id()) ? "nexomod.store.unfavorite" : "nexomod.store.favorite"),
//#endif
				Component.translatable("nexomod.store.uninstall")};
	}

	private int menuWidth() {
		return java.util.Arrays.stream(menuLines()).mapToInt(font::width).max().orElse(0) + 16;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (menu != null) {
			Installed.Mod mod = menu;
			int line = (int) Math.floor((event.y() - menuY - 2) / 16);
//#if >=26.4
			boolean inside = event.x() >= menuX && event.x() < menuX + menuWidth() && line >= 0 && line < 3;
//#else
			boolean inside = event.x() >= menuX && event.x() < menuX + menuWidth() && line >= 0 && line < 2;
//#endif
			menu = null;
			if (inside) {
				if (line == 0) toggle(mod);
//#if >=26.4
				else if (line == 1) favorite(mod);
//#endif
				else askUninstall(mod);
			}
			return true;
		}
		if (page == Page.MODS && event.button() == InputConstants.MOUSE_BUTTON_RIGHT && event.x() >= left() && event.y() >= top()) {
			List<Installed.Mod> mods = shownMods();
			int i = offset + (int) (event.y() - top()) / ROW;
			if (i < Math.min(mods.size(), offset + rows()) && !mods.get(i).fixed()) {
				menu = mods.get(i);
				menuX = Math.min((int) event.x(), width - menuWidth() - 2);
//#if >=26.4
				menuY = Math.min((int) event.y(), height - 54);
//#else
				menuY = Math.min((int) event.y(), height - 38);
//#endif
				return true;
			}
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
//#if >=26.4
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		final int mouseX = graphics.mouseX(), mouseY = graphics.mouseY();
		final float partialTick = graphics.partialTicks();
//#else
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
//#endif
		graphics.fill(0, 0, width, height, NexoStyle.PANEL_BG);
		graphics.fill(0, 0, RAIL, height, NexoStyle.PANEL);
		graphics.fill(RAIL, 0, RAIL + 1, height, NexoStyle.LINE);
		NexoShapes.fillLogoRamp(graphics, 0, width, width, 0, 2, 255);
		if (page == Page.MODS) extractMods(graphics, mouseX, mouseY);
		else if (page == Page.STORE) extractStore(graphics, mouseX, mouseY);
		else extractAdd(graphics);
//#if >=26.4
		super.extractRenderState(graphics);
		// Everything right of the rail comes up out of the background.
		float left = 1F - (System.currentTimeMillis() - shownAt) / (float) FADE_MS;
		if (left > 0) graphics.fill(RAIL + 1, 2, width, height, NexoStyle.fade(NexoStyle.INK, Math.min(1F, left)));
//#else
		super.extractRenderState(graphics, mouseX, mouseY, partialTick);
//#endif
		if (!status.getString().isEmpty()) {
			graphics.text(font, font.plainSubstrByWidth(status.getString(), right() - left()), left(), height - 12, NexoStyle.TEXT_SECONDARY);
		}
		if (menu != null) {
			int w = menuWidth();
//#if >=26.4
			NexoShapes.outlined(graphics, menuX, menuY, menuX + w, menuY + 52, NexoStyle.RAISED, NexoStyle.ACCENT, 4);
//#else
			NexoShapes.outlined(graphics, menuX, menuY, menuX + w, menuY + 36, NexoStyle.RAISED, NexoStyle.ACCENT, 4);
//#endif
			Component[] lines = menuLines();
			for (int i = 0; i < lines.length; i++) {
				int y = menuY + 2 + i * 16;
				if (mouseX >= menuX && mouseX < menuX + w && mouseY >= y && mouseY < y + 16) {
					graphics.fill(menuX + 1, y, menuX + w - 1, y + 16, NexoStyle.FIELD);
				}
//#if >=26.4
				graphics.text(font, lines[i], menuX + 8, y + 4, i == 2 ? NexoStyle.DANGER : NexoStyle.TEXT_PRIMARY);
//#else
				graphics.text(font, lines[i], menuX + 8, y + 4, i == 1 ? NexoStyle.DANGER : NexoStyle.TEXT_PRIMARY);
//#endif
			}
		}
	}

	private void extractMods(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		long on = installed.stream().filter(Installed.Mod::on).count();
		graphics.text(font, title, left(), 10, NexoStyle.TEXT_PRIMARY);
		Component counted = Component.translatable("nexomod.store.count", on, installed.size());
		graphics.text(font, counted, left(), 23, NexoStyle.MUTED);
		// How much of the folder is switched on.
		graphics.fill(left(), 36, right(), 38, NexoStyle.LINE);
		if (!installed.isEmpty()) {
			int filled = left() + (int) ((right() - left()) * on / installed.size());
			NexoShapes.fillLogoRamp(graphics, left(), right(), filled, 36, 38, 255);
		}
		List<Installed.Mod> mods = shownMods();
		for (int i = offset; i < Math.min(mods.size(), offset + rows()); i++) {
			Installed.Mod mod = mods.get(i);
			int y = top() + (i - offset) * ROW;
			if (mouseX >= left() && mouseX < right() && mouseY >= y && mouseY < y + ROW) {
				graphics.fill(left(), y, right(), y + ROW - 2, NexoStyle.RAISED);
			}
			icon(graphics, Icons.jar(mod.file()), mod.name(), left() + 3, y + 2, 20);
			// Switched here, but the running game has not caught up.
			String note = mod.on() != mod.loaded() || HotLoader.unloaded(mod.file())
					? Component.translatable("nexomod.store.restart").getString()
					: mod.fixed() ? Component.translatable("nexomod.store.fixed").getString() : "";
//#if >=26.4
			Component side = Component.translatable("nexomod.store.side." + switch (mod.environment()) {
				case "client" -> "client";
				case "server" -> "server";
				default -> "both";
			});
			// Chips line up whether or not the row has a Settings button.
			int chip = right() - SETTINGS_END - 6 - font.width(side) - 10;
			// On a narrow window the name matters more than the chip.
			boolean room = chip - left() - 36 >= 120;
			if (room) {
				sideChip(graphics, mod.environment(), side, chip, y + 6, font.width(side) + 10);
			}
			int end = room ? chip - 6 : right() - SETTINGS_END - 6;
//#else
			int end = right() - Switch.WIDTH - 12 - (configs.containsKey(mod.id()) && mod.loaded() && mod.on() ? SETTINGS + 6 : 0);
//#endif
			int noteWidth = Math.min(font.width(note), (end - left()) / 2);
			int space = end - left() - 36 - noteWidth;
			graphics.text(font, font.plainSubstrByWidth(mod.name(), space), left() + 29, y + 3,
					mod.on() ? NexoStyle.TEXT_PRIMARY : NexoStyle.MUTED);
			graphics.text(font, font.plainSubstrByWidth(mod.version(), space), left() + 29, y + 13, NexoStyle.MUTED);
			graphics.text(font, font.plainSubstrByWidth(note, noteWidth), end - noteWidth, y + 8, NexoStyle.TEXT_SECONDARY);
		}
	}

//#if >=26.4
	/** Client in one colour, server in the other, a run from one to the other for both. */
	private void sideChip(GuiGraphicsExtractor graphics, String environment, Component side, int x, int y, int w) {
		int from = environment.equals("server") ? SERVER_SIDE : CLIENT_SIDE;
		int to = environment.equals("client") ? CLIENT_SIDE : SERVER_SIDE;
		for (int i = 0; i < w; i++) {
			int inset = i == 0 || i == w - 1 ? 2 : i == 1 || i == w - 2 ? 1 : 0;
			graphics.fill(x + i, y + inset, x + i + 1, y + 13 - inset, NexoStyle.mix(from, to, i / (float) (w - 1)));
		}
		graphics.text(font, side, x + 5, y + 3, NexoStyle.INK, false);
	}

//#endif
	private void extractStore(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		if (hits == null) return;
		for (int i = offset * columns(); i < Math.min(hits.size(), (offset + rows()) * columns()); i++) {
			Modrinth.Hit hit = hits.get(i);
			int w = cardWidth();
			int x = left() + (i % columns()) * (w + GAP);
			int y = top() + (i / columns() - offset) * step();
			boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + CARD;
			NexoShapes.outlined(graphics, x, y, x + w, y + CARD, NexoStyle.RAISED, hover ? NexoStyle.ACCENT : NexoStyle.LINE, 4);
			icon(graphics, Icons.remote(hit.icon()), hit.title(), x + 6, y + 6, 32);
			int text = w - 50;
			graphics.text(font, font.plainSubstrByWidth(hit.title(), text), x + 44, y + 6, NexoStyle.TEXT_PRIMARY);
			graphics.text(font, font.plainSubstrByWidth(hit.author() + "  " + compact(hit.downloads()), text), x + 44, y + 16, NexoStyle.MUTED);
			var lines = font.split(Component.literal(hit.description()), text);
			for (int line = 0; line < Math.min(2, lines.size()); line++) {
				graphics.text(font, lines.get(line), x + 44, y + 27 + line * 10, NexoStyle.TEXT_SECONDARY);
			}
		}
	}

	private void extractAdd(GuiGraphicsExtractor graphics) {
		graphics.text(font, label(Page.ADD), left(), 12, NexoStyle.TEXT_PRIMARY);
		int bottom = height - 68;
		NexoShapes.outlined(graphics, left(), top(), right(), bottom, NexoStyle.FIELD, NexoStyle.ACCENT, 6);
		int middle = (left() + right()) / 2;
		graphics.centeredText(font, Component.translatable("nexomod.store.drop"), middle, (top() + bottom) / 2 - 10, NexoStyle.TEXT_PRIMARY);
		graphics.centeredText(font, Component.translatable("nexomod.store.dropHint"), middle, (top() + bottom) / 2 + 4, NexoStyle.MUTED);
	}

	private void icon(GuiGraphicsExtractor graphics, Identifier icon, String name, int x, int y, int size) {
		if (icon != null) {
//#if >=26.4
			graphics.blit(GuiPipeline.TEXTURED, icon, x, y, 0F, 0F, size, size, Icons.SIZE, Icons.SIZE, Icons.SIZE, Icons.SIZE);
//#else
			graphics.blit(RenderPipelines.GUI_TEXTURED, icon, x, y, 0F, 0F, size, size, Icons.SIZE, Icons.SIZE, Icons.SIZE, Icons.SIZE);
//#endif
			return;
		}
		graphics.fill(x, y, x + size, y + size, NexoStyle.FIELD);
		graphics.centeredText(font, name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase(Locale.ROOT), x + size / 2,
				y + size / 2 - 4, NexoStyle.ACCENT);
	}

	private static String compact(long n) {
		if (n >= 1_000_000) return String.format(Locale.ROOT, "%.1fM", n / 1e6);
		if (n >= 1_000) return String.format(Locale.ROOT, "%.0fk", n / 1e3);
		return Long.toString(n);
	}

	@Override
	public void onFilesDrop(List<java.nio.file.Path> files) {
		offer(files);
	}

	private void addPath() {
		String typed = path.trim().replaceAll("^[\"']|[\"']$", "");
		if (typed.startsWith("~/")) typed = System.getProperty("user.home") + typed.substring(1);
		if (typed.isEmpty()) return;
		try {
			offer(List.of(java.nio.file.Path.of(typed)));
		} catch (java.nio.file.InvalidPathException e) {
			status = Component.literal(e.getReason());
		}
	}

	/** Reads the files, then asks. Nothing is copied or run before the yes. */
	private void offer(List<java.nio.file.Path> files) {
		if (files.size() > MAX_FILES) {
			status = Component.translatable("nexomod.store.tooMany", MAX_FILES);
			return;
		}
		Thread.ofVirtual().name("nexo-mod-read").start(() -> {
			List<Modrinth.Local> picked = new ArrayList<>();
			try {
				for (java.nio.file.Path file : files) picked.add(Modrinth.read(file));
			} catch (Exception e) {
				NexoMod.LOGGER.warn("[nexomod] Cannot add a file.", e);
				minecraft.execute(() -> status = Component.literal(Modrinth.plain(String.valueOf(e.getMessage()))));
				return;
			}
			minecraft.execute(() -> {
				// Not over another question, and not after the player left.
				if (minecraft.gui.screen() == this && !picked.isEmpty()) askAdd(picked);
			});
		});
	}

	private void askAdd(List<Modrinth.Local> picked) {
		StringBuilder list = new StringBuilder();
		for (Modrinth.Local local : picked) {
			String name = Modrinth.plain(local.file());
			list.append('\n').append(name.length() > 40 ? name.substring(0, 39) + "\u2026" : name);
		}
		minecraft.gui.setScreen(new ConfirmScreen(yes -> {
			minecraft.gui.setScreen(this);
			if (!yes) return;
			status = Component.translatable("nexomod.store.adding");
			NexoModInstall.addFiles(minecraft, picked, why -> minecraft.execute(() -> {
				status = why == null ? Component.empty() : Component.literal(Modrinth.plain(why));
				installed = visible();
				if (minecraft.gui.screen() == this) layoutRows();
			}));
		}, Component.translatable("nexomod.store.add.ask"), Component.translatable("nexomod.store.add.body").append(list.toString())));
	}

	/** Off applies on the next start. On is loaded now where possible. */
	private void toggle(Installed.Mod mod) {
		try {
			String blocker = Installed.blocker(mod, !mod.on());
			if (blocker != null) {
				status = Component.translatable(mod.on() ? "nexomod.store.needed" : "nexomod.store.blocked", blocker);
				return;
			}
			if (mod.on()) {
				boolean unpatched = HotLoader.unload(mod.file());
//#if >=26.4
				// Loaded at startup: there is no earlier code to put back, so silence what it injected.
				HotLoader.Muted muted = null;
				try {
					if (!unpatched && mod.loaded()) muted = HotLoader.mute(mod.file());
				} catch (Exception e) {
					// It is still switched off for the next start.
					NexoMod.LOGGER.warn("[nexomod] Could not silence {} now.", mod.id(), e);
				}
//#endif
				Installed.set(mod, false);
				status = unpatched ? Component.translatable("nexomod.store.unpatched", mod.name())
//#if >=26.4
						: muted != null ? Component.translatable("nexomod.store.partly", mod.name())
//#endif
						: mod.loaded() ? Component.translatable("nexomod.store.offLater", mod.name()) : Component.empty();
			} else {
				java.nio.file.Path file = Installed.set(mod, true);
				status = Component.empty();
				if (HotLoader.unloaded(file)) status = Component.translatable("nexomod.store.restart");
				if (!mod.loaded()) NexoModInstall.loadExisting(minecraft, file, Installed.sha512(file));
			}
		} catch (Exception e) {
			NexoMod.LOGGER.warn("[nexomod] Could not switch {}.", mod.id(), e);
			status = Component.translatable("nexomod.store.toggleFailed");
		}
		installed = visible();
		layoutRows();
	}

	/** Files waiting to be deleted when the game closes are already gone for the player. */
	private static List<Installed.Mod> visible() {
		return Installed.list().stream().filter(m -> !removed.contains(m.file())).toList();
	}

	private void askUninstall(Installed.Mod mod) {
		String blocker = mod.on() ? Installed.blocker(mod, false) : null;
		if (blocker != null) {
			status = Component.translatable("nexomod.store.needed", blocker);
			return;
		}
		minecraft.gui.setScreen(new ConfirmScreen(yes -> {
			if (yes) uninstall(mod);
			minecraft.gui.setScreen(this);
		}, Component.translatable("nexomod.store.uninstall.ask", mod.name()), Component.literal(mod.file().getFileName().toString())));
	}

	private void uninstall(Installed.Mod mod) {
		try {
			HotLoader.unload(mod.file());
			if (mod.loaded()) {
				// The running game may still read from the jar, so it is switched off now and deleted on exit.
				java.nio.file.Path off = mod.on() ? Installed.set(mod, false) : mod.file();
				off.toFile().deleteOnExit();
				removed.add(off);
				status = Component.translatable("nexomod.store.removedLater", mod.name());
			} else {
				java.nio.file.Files.delete(mod.file());
				status = Component.empty();
			}
		} catch (Exception e) {
			NexoMod.LOGGER.warn("[nexomod] Could not uninstall {}.", mod.id(), e);
			status = Component.translatable("nexomod.store.toggleFailed");
		}
	}

	private void search() {
		int mine = ++search;
		String asked = storeQuery;
		status = Component.translatable("nexomod.store.searching");
		hits = List.of();
		offset = 0;
		layoutRows();
		Thread.ofVirtual().name("nexo-mod-search").start(() -> {
			List<Modrinth.Hit> found;
			Component result;
			try {
				found = Modrinth.search(asked);
				result = found.isEmpty() ? Component.translatable("nexomod.store.none") : Component.empty();
			} catch (Exception e) {
				NexoMod.LOGGER.warn("[nexomod] Mod search failed.", e);
				found = List.of();
				result = Component.translatable("nexomod.store.error");
			}
			List<Modrinth.Hit> shown = found;
			Component line = result;
			minecraft.execute(() -> {
				// An older search must not overwrite a newer one.
				if (mine != search) return;
				hits = shown;
				status = line;
				if (minecraft.gui.screen() == this) layoutRows();
			});
		});
	}

	/** Works out everything an install would bring, so the question can name it. */
	private void plan(Modrinth.Hit hit) {
		status = Component.translatable("nexomod.store.checking", hit.title());
		Thread.ofVirtual().name("nexo-mod-plan").start(() -> {
			try {
				List<Modrinth.Item> items = Modrinth.plan(hit.id());
				minecraft.execute(() -> {
					status = Component.empty();
					if (minecraft.gui.screen() == this) confirm(hit, items);
				});
			} catch (Exception e) {
				NexoMod.LOGGER.warn("[nexomod] Could not plan {}.", hit.id(), e);
				minecraft.execute(() -> status = Component.translatable("nexomod.store.error"));
			}
		});
	}

	private void confirm(Modrinth.Hit hit, List<Modrinth.Item> items) {
		confirm(hit, items, 0);
	}

	/** The dialog cuts long text off, so a long plan is paged and every file is seen before the last yes. */
	private void confirm(Modrinth.Hit hit, List<Modrinth.Item> items, int page) {
		// Planned dependencies first; shown from the project down, indented as a tree.
		List<Modrinth.Item> tree = items.reversed();
		int perPage = 5;
		int pages = Math.max(1, (tree.size() + perPage - 1) / perPage);
		StringBuilder list = new StringBuilder();
		for (Modrinth.Item item : tree.subList(page * perPage, Math.min(tree.size(), (page + 1) * perPage))) {
			String title = item.title().length() > 30 ? item.title().substring(0, 29) + "\u2026" : item.title();
			list.append('\n').append("  ".repeat(Math.min(item.depth(), 5))).append(item.depth() > 0 ? "\u2514 " : "").append(title)
					.append("  (").append(compact(item.downloads())).append(')');
			if (item.risky()) list.append("  ").append(Component.translatable("nexomod.store.risky").getString());
		}
		list.append("\n[").append(page + 1).append('/').append(pages).append(", ").append(tree.size()).append(" \u2193]");
		minecraft.gui.setScreen(new ConfirmScreen(yes -> {
			if (yes && page + 1 < pages) {
				confirm(hit, items, page + 1);
				return;
			}
			if (yes) {
				status = Component.translatable("nexomod.store.working", hit.title());
				NexoModInstall.install(minecraft, items, () -> minecraft.execute(() -> {
					status = Component.empty();
					installed = visible();
					if (minecraft.gui.screen() == this) layoutRows();
				}));
			}
			minecraft.gui.setScreen(this);
		}, Component.translatable("nexomod.store.ask", hit.title(), hit.author()),
				// The warning is on the first page; later pages have the room for files.
				(page == 0 ? Component.translatable("nexomod.store.ask.body") : Component.empty()).append(list.toString())));
	}

	@Override
	public void onClose() {
		minecraft.gui.setScreen(parent);
	}

//#if >=26.4
	/** Filled gold when the mod is a favourite, an outline when not. */
	private static final class Star extends net.minecraft.client.gui.components.AbstractButton {
		private static final String[] SHAPE = {
				"....#....",
				"...###...",
				"...###...",
				"#########",
				".#######.",
				"..#####..",
				"..#####..",
				".###.###.",
				".#.....#."};
		private final boolean filled;
		private final Runnable press;

		Star(int x, int y, boolean filled, Component name, Runnable press) {
			super(x, y, STAR, STAR, name);
			this.filled = filled;
			this.press = press;
		}

		@Override
		public void onPress(net.minecraft.client.input.InputWithModifiers input) {
			press.run();
		}

		@Override
		protected void extractContents(GuiGraphicsExtractor graphics) {
		final int mouseX = graphics.mouseX(), mouseY = graphics.mouseY();
		final float partialTick = graphics.partialTicks();
			int colour = filled ? GOLD : (isHovered() || isFocused()) ? NexoStyle.TEXT_PRIMARY : NexoStyle.MUTED;
			for (int row = 0; row < SHAPE.length; row++) {
				for (int column = 0; column < SHAPE[row].length(); column++) {
					if (!set(column, row)) continue;
					// An empty star is its edge: the pixels with a neighbour outside the shape.
					if (filled || !set(column - 1, row) || !set(column + 1, row) || !set(column, row - 1) || !set(column, row + 1)) {
						int x = getX() + 3 + column;
						int y = getY() + 3 + row;
						graphics.fill(x, y, x + 1, y + 1, colour);
					}
				}
			}
		}

		private static boolean set(int column, int row) {
			return row >= 0 && row < SHAPE.length && column >= 0 && column < SHAPE[row].length() && SHAPE[row].charAt(column) == '#';
		}

		@Override
		protected void updateWidgetNarration(net.minecraft.client.gui.narration.NarrationElementOutput output) {
			defaultButtonNarrationText(output);
		}
	}

//#endif
	/** Flat until it is the selected one. */
	private static final class Tab extends net.minecraft.client.gui.components.AbstractButton {
		private final boolean selected;
		private final Runnable press;

		Tab(int x, int y, int width, int height, Component name, boolean selected, Runnable press) {
			super(x, y, width, height, name);
			this.selected = selected;
			this.press = press;
		}

		@Override
		public void onPress(net.minecraft.client.input.InputWithModifiers input) {
			press.run();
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
			if (selected) {
				graphics.fill(x, y, x + getWidth(), y + getHeight(), NexoStyle.mix(NexoStyle.INK, NexoStyle.ACCENT, 0.18F));
				graphics.fill(x, y + getHeight() - 2, x + getWidth(), y + getHeight(), NexoStyle.ACCENT);
//#if >=26.4
			} else if ((isHovered() || isFocused())) {
//#else
			} else if (isHoveredOrFocused()) {
//#endif
				graphics.fill(x, y, x + getWidth(), y + getHeight(), NexoStyle.RAISED);
			}
			graphics.centeredText(net.minecraft.client.Minecraft.getInstance().font, getMessage(), x + getWidth() / 2,
					y + (getHeight() - 8) / 2, selected ? NexoStyle.TEXT_PRIMARY : NexoStyle.MUTED);
		}

		@Override
		protected void updateWidgetNarration(net.minecraft.client.gui.narration.NarrationElementOutput output) {
			defaultButtonNarrationText(output);
		}
	}
}
