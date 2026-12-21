package dev.nexoclient.nexomod.screen;

import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import dev.nexoclient.nexomod.hud.NexoStatsConfig;
import dev.nexoclient.nexomod.hud.NexoStatsRegistry;

/** One checkbox per registered stat line — see {@code hud.NexoStatsHud} for why this is one module, not ten. */
public class NexoStatsConfigScreen extends NexoModalScreen {
	private static final int ROW_WIDTH = 220;

	/** Survives across {@code init()} rebuilds — a fresh {@link NexoTextField} would forget it otherwise. */
	private String query = "";
	private boolean refocusSearch;

	public NexoStatsConfigScreen(Screen parent) {
		super(Component.translatable("nexomod.stats.title"), parent);
	}

	@Override
	protected void init() {
		super.init();
		layout.defaultCellSetting().alignHorizontallyCenter();
		layout.addChild(new StringWidget(title.copy().withStyle(style -> style.withColor(NexoStyle.TEXT_PRIMARY).withBold(true)), font));

		NexoConfig modConfig = NexoConfig.get();
		layout.addChild(new NexoModuleRow(0, 0, ROW_WIDTH, 36,
				Component.translatable("nexomod.qol.enabled"),
				Component.translatable("nexomod.stats.description"),
				modConfig::statsHudEnabled,
				() -> modConfig.setStatsHudEnabled(!modConfig.statsHudEnabled())));

		NexoTextField searchField = new NexoTextField(0, 0, ROW_WIDTH, 20);
		searchField.setHint(Component.translatable("nexomod.stats.search"));
		searchField.setValue(query);
		searchField.moveCursorToEnd(false);
		searchField.setResponder(value -> {
			query = value;
			refocusSearch = true;
			rebuildWidgets();
		});
		layout.addChild(searchField);
		setInitialFocus(searchField);
		if (refocusSearch) {
			// setInitialFocus skips focus unless the last input was the keyboard; the rebuilt box must keep typing.
			setFocused(searchField);
			searchField.setFocused(true);
			refocusSearch = false;
		}

		layout.addChild(CycleButton.<Integer>builder(seconds -> Component.literal(seconds + "s"), modConfig.fpsWindowSeconds())
				.withValues(1, 5, 10)
				.create(0, 0, ROW_WIDTH, 20, Component.translatable("nexomod.stats.fpsWindow"),
						(button, value) -> modConfig.setFpsWindowSeconds(value)));

		NexoStatsConfig config = NexoStatsConfig.get();
		String needle = query.toLowerCase();
		for (NexoStatsRegistry.Stat stat : NexoStatsRegistry.stats()) {
			if (!needle.isEmpty() && !stat.label().getString().toLowerCase().contains(needle)) {
				continue;
			}
			layout.addChild(CycleButton.onOffBuilder(config.isEnabled(stat.id()))
					.create(0, 0, ROW_WIDTH, 20, stat.label(),
							(button, value) -> config.setEnabled(stat.id(), value)));
		}
		layout.addChild(Button.builder(Component.translatable("nexomod.qol.editLayout"),
						button -> minecraft.gui.setScreen(new NexoHudEditorScreen(this)))
				.size(ROW_WIDTH, 20).build());

		finishLayout();
	}
}
