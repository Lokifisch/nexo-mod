package dev.nexoclient.nexomod.screen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Look-and-feel category: the menu re-skin toggles and background style options. */
public class NexoAppearanceScreen extends NexoOptionScreen {
	public NexoAppearanceScreen(Screen lastScreen) {
		super(lastScreen, Component.translatable("nexomod.settings.appearance.title"), new NexoSettingsOptionList(NexoAppearanceScreen::addRows));
	}

	private static void addRows(NexoSettingsOptionList list) {
		NexoConfig config = NexoConfig.get();
		list.addWidgetRow(CycleButton.onOffBuilder(config.customMenusEnabled())
				.create(list.rowX(), 0, list.rowWidth(), list.rowHeight(), Component.translatable("nexomod.settings.customMenus"),
						(button, value) -> config.setCustomMenusEnabled(value)));
		list.addWidgetRow(CycleButton.onOffBuilder(config.customFontEnabled())
				.create(list.rowX(), 0, list.rowWidth(), list.rowHeight(), Component.translatable("nexomod.settings.customFont"),
						(button, value) -> {
							config.setCustomFontEnabled(value);
							// Font providers are resolved once per resource reload, not per frame — flipping
							// the config alone doesn't change what's already been baked into the active FontSet.
							Minecraft.getInstance().reloadResourcePacks();
						}));
		list.addWidgetRow(CycleButton.onOffBuilder(config.smoothEdgesEnabled())
				.create(list.rowX(), 0, list.rowWidth(), list.rowHeight(), Component.translatable("nexomod.settings.smoothEdges"),
						(button, value) -> config.setSmoothEdgesEnabled(value)));
		list.addWidgetRow(CycleButton.onOffBuilder(config.windowTitleServerEnabled())
				.withTooltip(value -> net.minecraft.client.gui.components.Tooltip.create(Component.translatable("nexomod.settings.windowTitleServer.tooltip")))
				.create(list.rowX(), 0, list.rowWidth(), list.rowHeight(), Component.translatable("nexomod.settings.windowTitleServer"),
						(button, value) -> {
							config.setWindowTitleServerEnabled(value);
							Minecraft.getInstance().updateTitle();
						}));
		list.addWidgetRow(CycleButton.onOffBuilder(config.titleNetworkEnabled())
				.withTooltip(value -> net.minecraft.client.gui.components.Tooltip.create(Component.translatable("nexomod.settings.titleNetwork.tooltip")))
				.create(list.rowX(), 0, list.rowWidth(), list.rowHeight(), Component.translatable("nexomod.settings.titleNetwork"),
						(button, value) -> config.setTitleNetworkEnabled(value)));
		CycleButton<NexoStyle.Theme> themeButton = CycleButton.<NexoStyle.Theme>builder(theme -> Component.literal(theme.label), config.theme())
				.withValues(NexoStyle.Theme.values())
				.create(list.rowX(), 0, list.rowWidth(), list.rowHeight(), Component.translatable("nexomod.settings.theme"),
						(button, value) -> config.setTheme(value));
		CycleButton<NexoConfig.BackgroundStyle> backgroundButton = CycleButton.<NexoConfig.BackgroundStyle>builder(NexoAppearanceScreen::backgroundLabel, config.backgroundStyle())
				.withValues(NexoConfig.BackgroundStyle.values())
				.create(list.rowX(), 0, list.rowWidth(), list.rowHeight(), Component.translatable("nexomod.settings.background"),
						(button, value) -> config.setBackgroundStyle(value));
		// Greyed out while the launcher's look is in use: pressing them would change nothing.
		Runnable syncState = () -> {
			boolean synced = NexoLauncherAppearance.current() != null;
			themeButton.active = !synced;
			backgroundButton.active = !synced;
		};
		list.addWidgetRow(CycleButton.onOffBuilder(config.launcherSyncEnabled())
				.withTooltip(value -> net.minecraft.client.gui.components.Tooltip.create(Component.translatable("nexomod.settings.launcherSync.tooltip")))
				.create(list.rowX(), 0, list.rowWidth(), list.rowHeight(), Component.translatable("nexomod.settings.launcherSync"),
						(button, value) -> {
							config.setLauncherSyncEnabled(value);
							syncState.run();
						}));
		syncState.run();
		list.addWidgetRow(themeButton);
		list.addWidgetRow(backgroundButton);
		list.addWidgetRow(CycleButton.<NexoConfig.MatrixColor>builder(NexoAppearanceScreen::matrixColorLabel, config.matrixColor())
				.withValues(NexoConfig.MatrixColor.values())
				.create(list.rowX(), 0, list.rowWidth(), list.rowHeight(), Component.translatable("nexomod.settings.matrixColor"),
						(button, value) -> config.setMatrixColor(value)));
		list.addWidgetRow(CycleButton.<NexoConfig.MatrixDensity>builder(NexoAppearanceScreen::matrixDensityLabel, config.matrixDensity())
				.withValues(NexoConfig.MatrixDensity.values())
				.create(list.rowX(), 0, list.rowWidth(), list.rowHeight(), Component.translatable("nexomod.settings.matrixDensity"),
						(button, value) -> config.setMatrixDensity(value)));

		// Per screen: Custom Menus above is the master switch; these switch single screens back to vanilla.
		list.addWidgetRow(new StringWidget(list.rowX(), 0, list.rowWidth(), list.rowHeight(),
				Component.translatable("nexomod.settings.skin.heading").withStyle(style -> style.withColor(NexoStyle.ACCENT).withBold(true)),
				Minecraft.getInstance().font));
		for (CycleButton<Boolean> button : skinButtons(list.rowX(), list.rowWidth(), list.rowHeight())) {
			list.addWidgetRow(button);
		}
	}

	/** One Nexo/Vanilla button per screen in {@link #SKIN_SCREENS}; also used by the setup wizard. */
	static java.util.List<CycleButton<Boolean>> skinButtons(int x, int width, int height) {
		NexoConfig config = NexoConfig.get();
		java.util.List<CycleButton<Boolean>> buttons = new java.util.ArrayList<>();
		for (SkinScreens screens : SKIN_SCREENS) {
			CycleButton<Boolean> button = CycleButton.<Boolean>builder(nexo -> Component.translatable(nexo ? "nexomod.settings.skin.nexo" : "nexomod.settings.skin.vanilla"),
							!config.skinOptedOut(screens.classNames()[0]))
					.withValues(true, false)
					.withTooltip(value -> net.minecraft.client.gui.components.Tooltip.create(Component.translatable("nexomod.settings.skin.tooltip")))
					.create(x, 0, width, height, Component.translatable(screens.labelKey()),
							(b, nexo) -> config.setSkinOptOut(java.util.List.of(screens.classNames()), !nexo));
			button.active = config.customMenusEnabled();
			buttons.add(button);
		}
		return buttons;
	}

	/**
	 * Screens that can be switched back to vanilla on their own. Matched on the exact class, so each
	 * entry names every class that is "that screen" to a player. Strings, not class literals: nothing
	 * here may load a screen just to be listed.
	 */
	private record SkinScreens(String labelKey, String... classNames) {
	}

	private static final String SCREENS = "net.minecraft.client.gui.screens.";
	private static final SkinScreens[] SKIN_SCREENS = {
			new SkinScreens("nexomod.settings.skin.title", SCREENS + "TitleScreen"),
			new SkinScreens("nexomod.settings.skin.pause", SCREENS + "PauseScreen"),
			new SkinScreens("nexomod.settings.skin.multiplayer", SCREENS + "multiplayer.JoinMultiplayerScreen"),
			new SkinScreens("nexomod.settings.skin.worlds", SCREENS + "worldselection.SelectWorldScreen",
					SCREENS + "worldselection.CreateWorldScreen"),
			new SkinScreens("nexomod.settings.skin.options", SCREENS + "options.OptionsScreen",
					SCREENS + "options.VideoSettingsScreen", SCREENS + "options.SoundOptionsScreen",
					SCREENS + "options.controls.ControlsScreen", SCREENS + "options.controls.KeyBindsScreen",
					SCREENS + "options.MouseSettingsScreen", SCREENS + "options.ChatOptionsScreen",
					SCREENS + "options.AccessibilityOptionsScreen", SCREENS + "options.LanguageSelectScreen",
					SCREENS + "options.SkinCustomizationScreen", SCREENS + "options.FontOptionsScreen",
					SCREENS + "options.OnlineOptionsScreen"),
	};

	/** What the QoL menu's search can find on this screen — see {@link NexoSettingsIndex}. */
	static void indexSettings() {
		Component where = Component.translatable("nexomod.settings.appearance.title");
		java.util.function.Function<Screen, Screen> open = NexoAppearanceScreen::new;
		for (String key : new String[] {"nexomod.settings.customMenus", "nexomod.settings.customFont", "nexomod.settings.smoothEdges",
				"nexomod.settings.windowTitleServer", "nexomod.settings.titleNetwork", "nexomod.settings.launcherSync",
				"nexomod.settings.theme", "nexomod.settings.background", "nexomod.settings.matrixColor", "nexomod.settings.matrixDensity"}) {
			NexoSettingsIndex.register(Component.translatable(key), where, open);
		}
		for (SkinScreens screens : SKIN_SCREENS) {
			NexoSettingsIndex.register(Component.translatable(screens.labelKey()), where, open);
		}
	}

	static Component backgroundLabel(NexoConfig.BackgroundStyle style) {
		String key = switch (style) {
			case STARFIELD -> "nexomod.settings.background.starfield";
			case MATRIX_RAIN -> "nexomod.settings.background.matrix";
			default -> "nexomod.settings.background." + style.name().toLowerCase(java.util.Locale.ROOT);
		};
		return Component.translatable(key);
	}

	private static Component matrixColorLabel(NexoConfig.MatrixColor color) {
		String key = switch (color) {
			case GREEN -> "nexomod.settings.matrixColor.green";
			case CYAN -> "nexomod.settings.matrixColor.cyan";
			case MAGENTA -> "nexomod.settings.matrixColor.magenta";
			case VIOLET -> "nexomod.settings.matrixColor.violet";
			case WHITE -> "nexomod.settings.matrixColor.white";
		};
		return Component.translatable(key);
	}

	private static Component matrixDensityLabel(NexoConfig.MatrixDensity density) {
		String key = switch (density) {
			case SPARSE -> "nexomod.settings.matrixDensity.sparse";
			case NORMAL -> "nexomod.settings.matrixDensity.normal";
			case DENSE -> "nexomod.settings.matrixDensity.dense";
		};
		return Component.translatable(key);
	}
}
