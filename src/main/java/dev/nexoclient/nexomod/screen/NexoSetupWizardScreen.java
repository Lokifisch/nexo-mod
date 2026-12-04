package dev.nexoclient.nexomod.screen;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.MultiLineTextWidget;
import net.minecraft.client.gui.components.ScrollableLayout;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import dev.nexoclient.nexomod.hud.NexoQolMenu;

/**
 * The first-run setup: look, which screens get it, a starting preset for the modules that have
 * them, and where to go next. Shown once from the title screen ({@link #openOnce}), and again
 * whenever the player picks it in Settings. Every choice writes the same settings the normal
 * screens do, as it is made; "Skip setup" is in the footer on every step and leaves what was
 * already changed alone.
 *
 * <p>Nothing here builds an {@code ItemStack}: the title screen can run before any world has
 * loaded the item components (see NEXOMOD_DEV_TOUR=cold).
 */
public class NexoSetupWizardScreen extends Screen {
	public static final int STEP_COUNT = 8;
	private static final int ROW_WIDTH = 250;
	private static final int BUTTON_WIDTH = 96;
	/** Cycle value for "module off" — presets are 0..n-1 and -1 is Custom, as in {@link NexoPresets.Table#match}. */
	private static final int OFF = -2;

	private final Screen lastScreen;
	private HeaderAndFooterLayout layout;
	private ScrollableLayout scrollArea;
	private int step;

	public NexoSetupWizardScreen(Screen lastScreen) {
		this(lastScreen, 0);
	}

	public NexoSetupWizardScreen(Screen lastScreen, int step) {
		super(Component.translatable("nexomod.setup.title"));
		this.lastScreen = lastScreen;
		this.step = Math.clamp(step, 0, STEP_COUNT - 1);
	}

	/**
	 * Called from the title screen's init, like the default-server hook beside it. Opens the wizard
	 * once on a fresh install; {@link NexoConfig#setupDone()} is already true for every install that
	 * predates the wizard and for a config that could not be read, so neither is ever asked.
	 * Marked done as it opens, not when it is finished: a window closed half way must not bring it
	 * back on every launch.
	 */
	public static void openOnce(Minecraft mc, Screen host) {
		NexoConfig config = NexoConfig.get();
		if (config.setupDone() || devTour()) {
			return;
		}
		// Not inside init(): the screen is not the current one yet, and setScreen from here would nest.
		mc.execute(() -> {
			if (config.setupDone() || mc.gui.screen() != host) {
				return;
			}
			config.markSetupDone();
			mc.gui.setScreen(new NexoSetupWizardScreen(host));
		});
	}

	/** The dev tours drive their own screens; a wizard opening over them would spoil every shot. */
	private static boolean devTour() {
		return FabricLoader.getInstance().isDevelopmentEnvironment() && System.getenv("NEXOMOD_DEV_TOUR") != null;
	}

	@Override
	protected void init() {
		// A fresh layout each time: init() runs again on every step change and a layout keeps what it was given.
		layout = new HeaderAndFooterLayout(this);
		layout.addTitleHeader(Component.translatable("nexomod.setup.step", step + 1, STEP_COUNT,
				Component.translatable("nexomod.setup.step." + step)), font);

		LinearLayout body = LinearLayout.vertical().spacing(6);
		body.defaultCellSetting().alignHorizontallyCenter();
		switch (step) {
			case 0 -> welcomeStep(body);
			case 1 -> lookStep(body);
			case 2 -> screensStep(body);
			case 3 -> modulesStep(body);
			case 4 -> extrasStep(body);
			case 5 -> menuStep(body);
			case 6 -> onlineStep(body);
			default -> doneStep(body);
		}
		// Measured before wrapping, as NexoSettingsScreen does: an unmeasured body makes the scroll range negative.
		body.arrangeElements();
		scrollArea = new ScrollableLayout(minecraft, body, layout.getContentHeight());
		scrollArea.setMinWidth(ROW_WIDTH);
		layout.addToContents(scrollArea);

		LinearLayout footer = layout.addToFooter(LinearLayout.horizontal().spacing(6));
		Button back = footer.addChild(Button.builder(Component.translatable("nexomod.setup.back"), b -> go(step - 1))
				.width(BUTTON_WIDTH).build());
		back.active = step > 0;
		footer.addChild(Button.builder(Component.translatable(step == STEP_COUNT - 1 ? "nexomod.setup.finish" : "nexomod.setup.next"),
				b -> {
					if (step == STEP_COUNT - 1) {
						onClose();
					} else {
						go(step + 1);
					}
				}).width(BUTTON_WIDTH).build());
		footer.addChild(Button.builder(Component.translatable("nexomod.setup.skip"), b -> onClose())
				.width(BUTTON_WIDTH).build());

		layout.visitWidgets(this::addRenderableWidget);
		repositionElements();
	}

	@Override
	protected void repositionElements() {
		if (scrollArea == null) {
			return;
		}
		scrollArea.setMaxHeight(layout.getContentHeight());
		layout.arrangeElements();
	}

	private void go(int next) {
		step = Math.clamp(next, 0, STEP_COUNT - 1);
		rebuildWidgets();
	}

	@Override
	public void onClose() {
		minecraft.gui.setScreen(lastScreen);
	}

	private void text(LinearLayout body, String key, Object... args) {
		body.addChild(new MultiLineTextWidget(Component.translatable(key, args)
				.withStyle(style -> style.withColor(NexoStyle.MUTED)), font).setMaxWidth(ROW_WIDTH).setCentered(true));
	}

	// ---- tour: welcome, extras, menu, online ----

	private void heading(LinearLayout body, String key) {
		body.addChild(new StringWidget(Component.translatable(key)
				.withStyle(style -> style.withColor(NexoStyle.ACCENT).withBold(true)), font));
	}

	private void welcomeStep(LinearLayout body) {
		heading(body, "nexomod.setup.welcome.heading");
		text(body, "nexomod.setup.welcome.1");
		text(body, "nexomod.setup.welcome.2");
		text(body, "nexomod.setup.welcome.3");
	}

	private void extrasStep(LinearLayout body) {
		NexoConfig config = NexoConfig.get();
		text(body, "nexomod.setup.extras.text");
		body.addChild(CycleButton.onOffBuilder(config.shulkerPreviewEnabled())
				.create(0, 0, ROW_WIDTH, 20, Component.translatable("nexomod.qol.shulkerPreview"),
						(button, value) -> config.setShulkerPreviewEnabled(value)));
		body.addChild(CycleButton.onOffBuilder(config.containerSearchEnabled())
				.create(0, 0, ROW_WIDTH, 20, Component.translatable("nexomod.qol.containerSearch"),
						(button, value) -> config.setContainerSearchEnabled(value)));
		text(body, "nexomod.setup.extras.pin", dev.nexoclient.nexomod.hud.NexoShulkerPreview.pinKeyName());
	}

	private void menuStep(LinearLayout body) {
		heading(body, "nexomod.setup.menu.heading");
		text(body, "nexomod.setup.menu.key", NexoQolMenu.toggleKeyName());
		text(body, "nexomod.setup.menu.hud");
		text(body, "nexomod.setup.menu.tabs");
	}

	private void onlineStep(LinearLayout body) {
		NexoConfig config = NexoConfig.get();
		text(body, "nexomod.setup.online.text");
		body.addChild(CycleButton.onOffBuilder(config.emoteSyncEnabled())
				.create(0, 0, ROW_WIDTH, 20, Component.translatable("nexomod.setup.online.emoteSync"),
						(button, value) -> config.setEmoteSyncEnabled(value)));
		text(body, "nexomod.setup.online.privacy");
	}

	// ---- look ----

	private void lookStep(LinearLayout body) {
		NexoConfig config = NexoConfig.get();
		text(body, "nexomod.setup.look.text");
		body.addChild(CycleButton.onOffBuilder(config.customMenusEnabled())
				.create(0, 0, ROW_WIDTH, 20, Component.translatable("nexomod.settings.customMenus"),
						(button, value) -> config.setCustomMenusEnabled(value)));
		// The launcher's look wins while sync is on, as in Appearance: pressing these would change nothing.
		boolean synced = NexoLauncherAppearance.current() != null;
		CycleButton<NexoStyle.Theme> theme = body.addChild(CycleButton.<NexoStyle.Theme>builder(t -> Component.literal(t.label), config.theme())
				.withValues(NexoStyle.Theme.values())
				.create(0, 0, ROW_WIDTH, 20, Component.translatable("nexomod.settings.theme"),
						(button, value) -> config.setTheme(value)));
		CycleButton<NexoConfig.BackgroundStyle> background = body.addChild(CycleButton.<NexoConfig.BackgroundStyle>builder(
						NexoAppearanceScreen::backgroundLabel, config.backgroundStyle())
				.withValues(NexoConfig.BackgroundStyle.values())
				.create(0, 0, ROW_WIDTH, 20, Component.translatable("nexomod.settings.background"),
						(button, value) -> config.setBackgroundStyle(value)));
		theme.active = !synced;
		background.active = !synced;
		if (synced) {
			text(body, "nexomod.setup.look.synced");
		}
	}

	// ---- 2: per-screen look ----

	private void screensStep(LinearLayout body) {
		text(body, "nexomod.setup.screens.text");
		for (CycleButton<Boolean> button : NexoAppearanceScreen.skinButtons(0, ROW_WIDTH, 20)) {
			body.addChild(button);
		}
	}

	// ---- 3: module presets ----

	private void modulesStep(LinearLayout body) {
		NexoConfig config = NexoConfig.get();
		text(body, "nexomod.setup.modules.text");
		body.addChild(presetChoice("nexomod.qol.crosshair", NexoPresets.CROSSHAIR, config::crosshairEnabled,
				config::setCrosshairEnabled, config::crosshairPreset, config::applyCrosshairPreset));
		body.addChild(presetChoice("nexomod.settings.armorHud.enabled", NexoPresets.ARMOR_HUD, config::armorHudEnabled,
				config::setArmorHudEnabled, config::armorHudPreset, config::applyArmorHudPreset));
	}

	/**
	 * Off, each preset, and Custom when the module is on with knobs that match none of them (so
	 * the button can show the truth without changing it; picking Custom again does nothing).
	 */
	private static CycleButton<Integer> presetChoice(String labelKey, NexoPresets.Table table, BooleanSupplier enabled,
			Consumer<Boolean> setEnabled, IntSupplier live, IntConsumer apply) {
		List<Integer> values = new ArrayList<>();
		values.add(OFF);
		for (int i = 0; i < table.size(); i++) {
			values.add(i);
		}
		if (enabled.getAsBoolean() && live.getAsInt() < 0) {
			values.add(-1);
		}
		int initial = !enabled.getAsBoolean() ? OFF : live.getAsInt();
		return CycleButton.<Integer>builder(value -> value == OFF ? Component.translatable("nexomod.setup.modules.off")
						: value < 0 ? Component.translatable("nexomod.preset.custom") : Component.translatable(table.langKey(value)), initial)
				.withValues(values)
				.create(0, 0, ROW_WIDTH, 20, Component.translatable(labelKey), (button, value) -> {
					if (value == OFF) {
						setEnabled.accept(false);
					} else if (value >= 0) {
						apply.accept(value);
						setEnabled.accept(true);
					}
				});
	}

	// ---- 4: done ----

	private void doneStep(LinearLayout body) {
		body.addChild(new StringWidget(Component.translatable("nexomod.setup.done.heading")
				.withStyle(style -> style.withColor(NexoStyle.ACCENT).withBold(true)), font));
		text(body, "nexomod.setup.done.menu", NexoQolMenu.toggleKeyName());
		text(body, "nexomod.setup.done.again");
	}
}
