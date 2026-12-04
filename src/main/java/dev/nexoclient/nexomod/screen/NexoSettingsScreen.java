package dev.nexoclient.nexomod.screen;

import java.util.function.Supplier;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.ScrollableLayout;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.layouts.GridLayout;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/**
 * Nexo's settings hub — a structural port of vanilla's {@code OptionsScreen}
 * (title header, two-column grid of category buttons, Done footer), built from
 * plain vanilla widgets so the global reskin mixins style it like every other
 * menu. Categories open {@link NexoOptionScreen}-based sub-screens; simple
 * standalone toggles sit directly in the grid, the way vanilla mixes both.
 */
public class NexoSettingsScreen extends Screen {
	private static final Component TITLE = Component.translatable("nexomod.settings.title");

	private final HeaderAndFooterLayout layout = new HeaderAndFooterLayout(this);
	private final Screen lastScreen;

	/** Wraps the category grid so the hub cannot outgrow the window. */
	private ScrollableLayout scrollArea;

	public NexoSettingsScreen(Screen lastScreen) {
		super(TITLE);
		this.lastScreen = lastScreen;
	}

	@Override
	protected void init() {
		layout.addTitleHeader(TITLE, font);

		GridLayout grid = new GridLayout();
		grid.defaultCellSetting().paddingHorizontal(4).paddingBottom(4).alignHorizontallyCenter();
		GridLayout.RowHelper helper = grid.createRowHelper(2);
		helper.addChild(openScreenButton(Component.translatable("nexomod.settings.appearance"), () -> new NexoAppearanceScreen(this)));
		// The menu key is a normal vanilla keybind (Controls > Miscellaneous); this just opens that screen.
		helper.addChild(openScreenButton(Component.translatable("nexomod.settings.menuKey", dev.nexoclient.nexomod.hud.NexoQolMenu.toggleKeyName()),
				() -> new net.minecraft.client.gui.screens.options.controls.KeyBindsScreen(this, minecraft.options)));
		helper.addChild(openScreenButton(Component.translatable("nexomod.setup.open"), () -> new NexoSetupWizardScreen(this)));
		helper.addChild(openScreenButton(Component.translatable("nexomod.settings.positionObscuring"), () -> new NexoPositionObscuringScreen(this)));
		helper.addChild(openScreenButton(Component.translatable("nexomod.settings.chat"), () -> new NexoChatScreen(this)));
		helper.addChild(openScreenButton(Component.translatable("nexomod.settings.servers"), () -> new NexoQuickServerScreen(this)));
		helper.addChild(openScreenButton(Component.translatable("nexomod.settings.serverProfiles"), () -> new NexoServerProfilesScreen(this)));
		helper.addChild(openScreenButton(Component.translatable("nexomod.settings.paperServer"), () -> new NexoPaperServerScreen(this)));
		// Bedrock Holes used to be named here. It lives in src/full now and this
		// class is compiled into the light jar too, so it arrives through the
		// registry instead — empty in light, one entry in full. Macros stayed
		// in src/main and are still named directly. See NexoExtraCategories.
		for (NexoExtraCategories.Category category : NexoExtraCategories.categories()) {
			helper.addChild(openScreenButton(category.label(), () -> category.factory().apply(this)));
		}
		helper.addChild(openScreenButton(Component.translatable("nexomod.settings.macros"), () -> new NexoMacroListScreen(this)));
		helper.addChild(CycleButton.onOffBuilder(NexoConfig.get().discordRpcEnabled())
				.create(0, 0, 150, 20, Component.translatable("nexomod.settings.discordRpc"), (button, value) -> {
					NexoConfig.get().setDiscordRpcEnabled(value);
					if (!value) {
						dev.nexoclient.nexomod.discord.DiscordRichPresence.get().clearActivity();
					}
				}));
		// Tooltipped, unlike its neighbours: this one publishes something about
		// the player to a service, and a bare on/off would not say so.
		helper.addChild(CycleButton.onOffBuilder(NexoConfig.get().badgeSyncEnabled())
				.withTooltip(value -> Tooltip.create(Component.translatable("nexomod.settings.badgeSync.tooltip")))
				.create(0, 0, 150, 20, Component.translatable("nexomod.settings.badgeSync"),
						(button, value) -> NexoConfig.get().setBadgeSyncEnabled(value)));
		helper.addChild(CycleButton.<NexoConfig.CapeVisibility>builder(NexoSettingsScreen::capeVisibilityLabel, NexoConfig.get().capeVisibility())
				.withValues(NexoConfig.CapeVisibility.values())
				.withTooltip(value -> Tooltip.create(Component.translatable("nexomod.settings.capeVisibility.tooltip")))
				.create(0, 0, 150, 20, Component.translatable("nexomod.settings.capeVisibility"),
						(button, value) -> NexoConfig.get().setCapeVisibility(value)));
		helper.addChild(CycleButton.<Integer>builder(level -> Component.literal(NexoConfig.CAPE_PHYSICS[level]), NexoConfig.get().capePhysics())
				.withValues(0, 1, 2)
				.withTooltip(value -> Tooltip.create(Component.literal("Capes move with real momentum: they lift when you run and flip upside down in a fast fall. Calm is gentle; Lively swings and flutters more; Off is vanilla's stiff cape.")))
				.create(0, 0, 150, 20, Component.literal("Cape physics"), (button, value) -> NexoConfig.get().setCapePhysics(value)));
		if (dev.nexoclient.nexomod.capes.NexoCapes.isReviewer()) {
			helper.addChild(openScreenButton(Component.literal("Review capes"), () -> new dev.nexoclient.nexomod.capes.NexoCapeReviewScreen(this)));
		}
		helper.addChild(CycleButton.booleanBuilder(Component.literal("Chat"), Component.literal("Menu"), NexoConfig.get().whoisChatDefault())
				.withTooltip(value -> Tooltip.create(Component.literal("What /whois does when you give it no mode. /whois <name> chat or gui overrides it.")))
				.create(0, 0, 150, 20, Component.literal("/whois opens in"), (button, value) -> NexoConfig.get().setWhoisChatDefault(value)));
		// Measured before wrapping, or ScrollableLayout derives a negative scroll
		// range from a zero-height content layout and hides every row until
		// something forces a second pass. Same trap as NexoQolOverlayScreen.init().
		grid.arrangeElements();
		scrollArea = new ScrollableLayout(minecraft, grid, layout.getContentHeight());
		scrollArea.setMinWidth(grid.getWidth());
		layout.addToContents(scrollArea);

		layout.addToFooter(Button.builder(CommonComponents.GUI_DONE, button -> onClose()).width(200).build());
		layout.visitWidgets(this::addRenderableWidget);
		repositionElements();
	}

	@Override
	protected void repositionElements() {
		if (scrollArea == null) {
			return;
		}
		// Recomputed every pass: the content band between header and footer is a
		// function of the window height, and this grid grows as Tactical registers
		// its categories, so "it fits today" is not something to rely on.
		scrollArea.setMaxHeight(layout.getContentHeight());
		layout.arrangeElements();
	}

	@Override
	public void onClose() {
		minecraft.gui.setScreen(lastScreen);
	}

	private static Component capeVisibilityLabel(NexoConfig.CapeVisibility visibility) {
		return Component.translatable(switch (visibility) {
			case EVERYONE -> "nexomod.settings.capeVisibility.everyone";
			case NO_ONE -> "nexomod.settings.capeVisibility.noOne";
		});
	}

	/** What the QoL menu's search can find on this screen — see {@link NexoSettingsIndex}. */
	static void indexSettings() {
		Component where = TITLE;
		java.util.function.Function<Screen, Screen> open = NexoSettingsScreen::new;
		for (String key : new String[] {"nexomod.setup.open", "nexomod.settings.discordRpc", "nexomod.settings.badgeSync", "nexomod.settings.capeVisibility"}) {
			NexoSettingsIndex.register(Component.translatable(key), where, open);
		}
		// Still plain English on the screen itself, so the same here.
		NexoSettingsIndex.register(Component.literal("Cape physics"), where, open);
		NexoSettingsIndex.register(Component.literal("/whois opens in"), where, open);
	}

	private Button openScreenButton(Component message, Supplier<Screen> screen) {
		return Button.builder(message, button -> minecraft.gui.setScreen(screen.get())).build();
	}
}
