package dev.nexoclient.nexomod.util;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.contents.TranslatableContents;

import dev.nexoclient.nexomod.NexoMod;
import dev.nexoclient.nexomod.screen.NexoArmorHudConfigScreen;
import dev.nexoclient.nexomod.screen.NexoConfig;
import dev.nexoclient.nexomod.screen.NexoHudEditorScreen;
import dev.nexoclient.nexomod.screen.NexoQolModules;
import dev.nexoclient.nexomod.screen.NexoQolOverlayScreen;
import dev.nexoclient.nexomod.screen.NexoSettingsScreen;

/**
 * A screenshot tour of the restyled screens, for checking them against the
 * design mockup without anyone driving the game: once a world is loaded it
 * opens each screen in turn, saves a screenshot of it to
 * {@code screenshots/tour-<name>.png}, and quits when done.
 *
 * <p>Dev-only twice over: it does nothing unless the game runs in Loom's
 * development environment ({@code gradle runClient}) <em>and</em> the
 * {@code NEXOMOD_DEV_TOUR} environment variable is set — an environment
 * variable because Gradle's run task passes those through without any build
 * script change. A release jar carries the class but never registers it.
 */
public final class NexoDevTour {
	/** Ticks to let a freshly loaded world settle (chunks, the intro fade) before the first shot. */
	private static final int WORLD_SETTLE_TICKS = 100;
	/** Ticks a screen is shown before its screenshot, so entrance animations finish. */
	private static final int SCREEN_SETTLE_TICKS = 30;

	private record Step(String name, Supplier<Screen> screen) {}

	private static final List<Step> STEPS = new ArrayList<>();
	private static int stepIndex = -1;
	private static int wait;
	private static boolean worldRequested;
	private static int waitingTicks;
	/** The dev run's world, in {@code run/saves/}. */
	private static final String WORLD = "New World";

	private static boolean stay;

	private NexoDevTour() {}

	public static void registerIfRequested() {
		if (!FabricLoader.getInstance().isDevelopmentEnvironment() || System.getenv("NEXOMOD_DEV_TOUR") == null) {
			return;
		}
		STEPS.add(new Step("qol", NexoQolOverlayScreen::new));
		// Opened from the menu, as a player would: the wide quick-settings layout.
		STEPS.add(new Step("armor-hud-settings", () -> new NexoArmorHudConfigScreen(new NexoQolOverlayScreen())));
		STEPS.add(new Step("nexo-settings", () -> new NexoSettingsScreen(null)));
		STEPS.add(new Step("hud-editor", () -> new NexoHudEditorScreen(null)));
		STEPS.add(new Step("aim-assist", () -> tacticalConfig("nexomod.qol.aimAssist")));
		STEPS.add(new Step("title", TitleScreen::new));
		STEPS.add(new Step("wardrobe", () -> new dev.nexoclient.nexomod.screen.NexoWardrobeScreen(null)));
		STEPS.add(new Step("wardrobe-emotes", NexoDevTour::emotesTab));
		STEPS.add(new Step("emote-wheel", dev.nexoclient.nexomod.screen.NexoEmoteWheelScreen::new));
		// With NEXOMOD_EMOTE_API on a local service, for the catalog: a dev client can't sign in.
		STEPS.add(new Step("shop-off", () -> {
			NexoConfig.get().setEmoteShopEnabled(false);
			return dev.nexoclient.nexomod.screen.NexoWardrobeScreen.shop(null);
		}));
		STEPS.add(new Step("shop-signed-out", () -> {
			NexoConfig.get().setEmoteShopEnabled(true);
			return dev.nexoclient.nexomod.screen.NexoWardrobeScreen.shop(null);
		}));
		STEPS.add(new Step("shop", NexoDevTour::signedInShop));
		STEPS.add(new Step("shop-moved", NexoDevTour::signedInShop));
		STEPS.add(new Step("shop-owned", () -> {
			Screen screen = signedInShop();
			try {
				var field = screen.getClass().getDeclaredField("shopFilter");
				field.setAccessible(true);
				field.set(screen, "owned");
			} catch (ReflectiveOperationException e) {
				throw new IllegalStateException(e);
			}
			return screen;
		}));
		// NEXOMOD_DEV_TOUR=stay:<step> opens just that screen and leaves it up, to
		// try it by hand instead of screenshotting it.
		String mode = System.getenv("NEXOMOD_DEV_TOUR");
		// NEXOMOD_DEV_TOUR=themes: the title screen once per theme, with its own background.
		if ("themes".equals(mode)) {
			STEPS.clear();
			var config = dev.nexoclient.nexomod.screen.NexoConfig.get();
			for (var theme : dev.nexoclient.nexomod.screen.NexoStyle.Theme.values()) {
				STEPS.add(new Step("title-" + theme.name().toLowerCase(java.util.Locale.ROOT), () -> {
					config.setTheme(theme);
					config.setBackgroundStyle(dev.nexoclient.nexomod.screen.NexoConfig.BackgroundStyle.THEME);
					return new TitleScreen();
				}));
			}
			STEPS.add(new Step("title-starfield", () -> {
				config.setTheme(dev.nexoclient.nexomod.screen.NexoStyle.Theme.NEXO);
				config.setBackgroundStyle(dev.nexoclient.nexomod.screen.NexoConfig.BackgroundStyle.STARFIELD);
				return new TitleScreen();
			}));
			// A launcher custom theme's colours, as sync would apply them.
			STEPS.add(new Step("title-custom-voxels", () -> {
				config.setBackgroundStyle(dev.nexoclient.nexomod.screen.NexoConfig.BackgroundStyle.NEBULA_VOXELS);
				dev.nexoclient.nexomod.screen.NexoStyle.applyCustom(new int[] {0x0a0a0d, 0xf2f2f5, 0xff8800, 0xff3c3c, 0xffae2b, 0x22b8ff, 0x3cffb0});
				return new TitleScreen();
			}));
		}
		// NEXOMOD_DEV_TOUR=pause: the pause menu and the server list over the world, see-through.
		if ("pause".equals(mode)) {
			STEPS.clear();
			var config = dev.nexoclient.nexomod.screen.NexoConfig.get();
			for (var style : new dev.nexoclient.nexomod.screen.NexoConfig.BackgroundStyle[] {
					dev.nexoclient.nexomod.screen.NexoConfig.BackgroundStyle.NEBULA_LIGHTNING,
					dev.nexoclient.nexomod.screen.NexoConfig.BackgroundStyle.STARFIELD,
					dev.nexoclient.nexomod.screen.NexoConfig.BackgroundStyle.EMBERS}) {
				String name = style.name().toLowerCase(java.util.Locale.ROOT);
				STEPS.add(new Step("pause-" + name, () -> {
					config.setTheme(dev.nexoclient.nexomod.screen.NexoStyle.Theme.NEBULA_LIGHTNING);
					config.setBackgroundStyle(style);
					return new net.minecraft.client.gui.screens.PauseScreen(true);
				}));
				STEPS.add(new Step("servers-" + name, () -> new net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen(
						new net.minecraft.client.gui.screens.PauseScreen(true))));
			}
		}
		// NEXOMOD_DEV_TOUR=titlecape: the title screen's figure wearing the cape template as a Nexo cape.
		if ("titlecape".equals(mode)) {
			STEPS.clear();
			STEPS.add(new Step("title-cape", () -> {
				try {
					dev.nexoclient.nexomod.capes.NexoCapes.devWear(Minecraft.getInstance().getUser().getProfileId(),
							java.nio.file.Files.readAllBytes(java.nio.file.Path.of("../../EmoteService/src/nexo_emotes/assets/cape_template.png")));
				} catch (java.io.IOException e) {
					NexoMod.LOGGER.error("dev tour: no cape template", e);
				}
				return new TitleScreen();
			}));
		}
		// NEXOMOD_DEV_TOUR=capetab: the wardrobe's Capes tab; point NEXOMOD_EMOTE_API at a local service with capes in it.
		if ("capetab".equals(mode)) {
			STEPS.clear();
			STEPS.add(new Step("capetab", () -> dev.nexoclient.nexomod.screen.NexoWardrobeScreen.capes(null)));
		}
		// NEXOMOD_DEV_TOUR=settings: the lifetime stats screen, the Appearance rows (per-screen look), and the menu's
		// search finding both modules and individual settings.
		if ("settings".equals(mode)) {
			STEPS.clear();
			STEPS.add(new Step("stats", () -> new dev.nexoclient.nexomod.screen.NexoStatsScreen(null)));
			STEPS.add(new Step("appearance", () -> new dev.nexoclient.nexomod.screen.NexoAppearanceScreen(null)));
			STEPS.add(new Step("search-cape", () -> searching("cape")));
			STEPS.add(new Step("search-look", () -> searching("look")));
		}
		// NEXOMOD_DEV_TOUR=onboarding: the setup wizard's four steps, the preset buttons (a preset, then
		// Custom after an edit) and the screenshot manager with its viewer and info editor, over sample pictures.
		if ("onboarding".equals(mode)) {
			STEPS.clear();
			for (int step = 0; step < dev.nexoclient.nexomod.screen.NexoSetupWizardScreen.STEP_COUNT; step++) {
				int shown = step;
				STEPS.add(new Step("setup-" + shown, () -> new dev.nexoclient.nexomod.screen.NexoSetupWizardScreen(null, shown)));
			}
			var config = NexoConfig.get();
			STEPS.add(new Step("crosshair-preset", () -> {
				config.setCrosshairEnabled(true);
				config.applyCrosshairPreset(0);
				return new dev.nexoclient.nexomod.screen.NexoCrosshairConfigScreen(new NexoQolOverlayScreen());
			}));
			STEPS.add(new Step("crosshair-custom", () -> {
				config.setCrosshairSize(config.crosshairSize() + 3);
				return new dev.nexoclient.nexomod.screen.NexoCrosshairConfigScreen(new NexoQolOverlayScreen());
			}));
			STEPS.add(new Step("armor-hud-preset", () -> {
				config.applyArmorHudPreset(2);
				return new NexoArmorHudConfigScreen(new NexoQolOverlayScreen());
			}));
			STEPS.add(new Step("shots", () -> sampleShots(0)));
			STEPS.add(new Step("shots-view", () -> sampleShots(1)));
			STEPS.add(new Step("shots-info", () -> sampleShots(2)));
		}
		if (mode.startsWith("stay:")) {
			stay = true;
			STEPS.removeIf(step -> !step.name().equals(mode.substring(5)));
		}
		NexoMod.LOGGER.info("dev tour: {} screens queued", STEPS.size());
		ClientTickEvents.END_CLIENT_TICK.register(NexoDevTour::tick);
	}

	/**
	 * The screenshot manager over a folder of generated pictures (gradients, a few sizes) in
	 * {@code tour-shots/}, with notes on two of them. {@code open}: 0 the manager, 1 its viewer, 2 the info editor.
	 */
	private static Screen sampleShots(int open) {
		java.nio.file.Path dir = Minecraft.getInstance().gameDirectory.toPath().resolve("tour-shots");
		try {
			java.nio.file.Files.createDirectories(dir);
			String[] names = {"2026-11-27_18.02.11", "2026-11-27_21.45.03", "2026-11-28_09.12.40", "2026-11-28_09.13.02",
					"2026-11-28_10.30.55", "2026-11-28_10.31.20", "2026-11-28_11.00.00_1", "2026-11-28_11.58.31"};
			for (int i = 0; i < names.length; i++) {
				java.nio.file.Path file = dir.resolve(names[i] + ".png");
				if (java.nio.file.Files.exists(file)) {
					continue;
				}
				int w = i % 3 == 0 ? 1280 : 640;
				int h = i % 3 == 0 ? 720 : 360;
				try (com.mojang.blaze3d.platform.NativeImage image = new com.mojang.blaze3d.platform.NativeImage(w, h, false)) {
					for (int y = 0; y < h; y++) {
						for (int x = 0; x < w; x++) {
							int r = (x * 255 / w + i * 40) & 255;
							int g = (y * 255 / h) & 255;
							int b = ((x + y) * 255 / (w + h) + i * 25) & 255;
							// ABGR, opaque.
							image.setPixelABGR(x, y, 0xFF000000 | b << 16 | g << 8 | r);
						}
					}
					image.writeToFile(file);
				}
			}
		} catch (java.io.IOException e) {
			NexoMod.LOGGER.error("dev tour: could not write sample screenshots", e);
		}
		var meta = new NexoScreenshotMeta(dir.resolve("notes.json"));
		meta.set("2026-11-28_09.12.40.png", NexoScreenshotMeta.info("Base build", "build, nether, wip", "Roof still missing over the farm"));
		meta.set("2026-11-27_21.45.03.png", NexoScreenshotMeta.info("PvP", "funny", ""));
		var screen = new dev.nexoclient.nexomod.screen.NexoScreenshotManagerScreen(null, dir, meta);
		return switch (open) {
			case 1 -> screen.viewScreenFor(2);
			case 2 -> screen.infoScreenFor(2);
			default -> screen;
		};
	}

	/** The QoL menu with {@code text} already typed into its search box. */
	private static Screen searching(String text) {
		var screen = new NexoQolOverlayScreen();
		try {
			var field = NexoQolOverlayScreen.class.getDeclaredField("query");
			field.setAccessible(true);
			field.set(screen, text);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
		return screen;
	}

	/** The Emotes tab with a few slots filled, the same reflection approach as the shop steps. */
	private static Screen emotesTab() {
		dev.nexoclient.nexomod.screen.NexoConfig.get().setEmoteWheel(new String[] {"wave", "", "cheer", "", "dance", "", "", "bow"});
		var screen = new dev.nexoclient.nexomod.screen.NexoWardrobeScreen(null);
		try {
			var field = screen.getClass().getDeclaredField("tab");
			field.setAccessible(true);
			for (Object constant : field.getType().getEnumConstants()) {
				if (constant.toString().equals("EMOTES")) {
					field.set(screen, constant);
				}
			}
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
		return screen;
	}

	/** Pretends a signed-in account by reflection, so no test path exists in the mod itself. */
	private static Screen signedInShop() {
		try {
			Class<?> account = dev.nexoclient.nexomod.emotes.NexoEmoteAccount.class;
			for (var entry : java.util.Map.of("online", (Object) true, "balance", 640, "tokenOwner", Minecraft.getInstance().getUser().getProfileId(),
					"earn", new dev.nexoclient.nexomod.emotes.NexoEmoteAccount.Earn(64, 120, true, 20, 5, 7, 150)).entrySet()) {
				var field = account.getDeclaredField(entry.getKey());
				field.setAccessible(true);
				field.set(null, entry.getValue());
			}
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
		return dev.nexoclient.nexomod.screen.NexoWardrobeScreen.shop(null);
	}

	private static void tick(Minecraft mc) {
		if (stepIndex == STEPS.size()) {
			return;
		}
		// NEXOMOD_DEV_TOUR=smoke: title screen, force every mixin onto its target, report, quit.
		// A mixin whose target moved crashes startup or fails the audit; look for NEXOMOD_SMOKE in the log.
		if ("smoke".equals(System.getenv("NEXOMOD_DEV_TOUR"))) {
			if (mc.gui.screen() instanceof TitleScreen && ++waitingTicks > 40) {
				String result;
				try {
					org.spongepowered.asm.mixin.MixinEnvironment.getCurrentEnvironment().audit();
					result = dev.nexoclient.nexomod.coords.ObfuscatedDebugEntries.allInstalled() ? "OK" : "F3_REPLACEMENT_MISSING";
				} catch (Throwable t) {
					NexoMod.LOGGER.error("NEXOMOD_SMOKE audit failed", t);
					result = "AUDIT_FAILED";
				}
				NexoMod.LOGGER.info("NEXOMOD_SMOKE {}", result);
				mc.stop();
				stepIndex = STEPS.size();
			}
			return;
		}
		// NEXOMOD_DEV_TOUR=cold: the wardrobe from a title screen no world has been
		// loaded behind, where item components are still unbound. The normal tour
		// loads a world first and cannot see what breaks here.
		if ("cold".equals(System.getenv("NEXOMOD_DEV_TOUR"))) {
			coldTick(mc);
			return;
		}
		if (stepIndex < 0) {
			// Waiting for the world: opened from the title screen once it is up,
			// and the tour starts once the player has stood there a moment.
			if (mc.player == null) {
				Screen shown = mc.gui.screen();
				if (++waitingTicks % 100 == 0) {
					NexoMod.LOGGER.info("dev tour: waiting for the world, showing {}",
							shown == null ? "nothing" : shown.getClass().getName());
				}
				// The dev world predates this Minecraft version, so opening it asks
				// whether to back it up first. A throwaway dev world: skip the backup.
				// Then, once upgraded, whether to join it now.
				if (shown != null) {
					pressByKey(shown, "selectWorld.backupJoinSkipButton");
					if (shown instanceof net.minecraft.client.gui.screens.ConfirmScreen) {
						pressByKey(shown, "gui.yes");
					}
				}
				// From the title screen as soon as it is up — or after 15s whatever is
				// showing, since a first-run or notice screen may sit in front of it.
				if (!worldRequested && (shown instanceof TitleScreen || waitingTicks > 300)) {
					worldRequested = true;
					mc.createWorldOpenFlows().openWorld(WORLD, () -> mc.gui.setScreen(new TitleScreen()));
				}
				return;
			}
			if (wait == 0) {
				// Something for the Armor HUD preview to show. Dev world only, which
				// has cheats on; the dev config is a throwaway too.
				NexoConfig.get().setArmorHudEnabled(true);
				for (String piece : List.of("head with diamond_helmet", "chest with iron_chestplate",
						"legs with netherite_leggings", "feet with golden_boots")) {
					mc.player.connection.sendCommand("item replace entity @s armor." + piece);
				}
			}
			if (++wait < WORLD_SETTLE_TICKS) {
				return;
			}
			if ("capes".equals(System.getenv("NEXOMOD_DEV_TOUR"))) {
				capesTick(mc, wait - WORLD_SETTLE_TICKS);
				return;
			}
			advance(mc);
			return;
		}
		if (stay || ++wait < SCREEN_SETTLE_TICKS) {
			return;
		}
		String file = "tour-" + STEPS.get(stepIndex).name() + ".png";
		Screenshot.grab(mc.gameDirectory, file, mc.gameRenderer.mainRenderTarget(), 1,
				message -> NexoMod.LOGGER.info("dev tour: {}", message.getString()));
		advance(mc);
	}

	/**
	 * NEXOMOD_DEV_TOUR=capes: the template cape on the player, seen from behind standing,
	 * running, running with wavy capes off, and on an elytra.
	 */
	private static void capesTick(Minecraft mc, int t) {
		String shot = null;
		if (t > 151 && t < 191) {
			// Keys don't reach an unfocused window, so the run is a push every tick.
			var look = mc.player.getLookAngle();
			mc.player.setSprinting(true);
			mc.player.setDeltaMovement(look.x * 0.45, mc.player.getDeltaMovement().y, look.z * 0.45);
		}
		switch (t) {
			case 0 -> {
				try {
					dev.nexoclient.nexomod.capes.NexoCapes.devWear(mc.player.getUUID(),
							java.nio.file.Files.readAllBytes(java.nio.file.Path.of("../../EmoteService/src/nexo_emotes/assets/cape_template.png")));
				} catch (java.io.IOException e) {
					NexoMod.LOGGER.error("dev tour: no cape template", e);
				}
				mc.player.connection.sendCommand("item replace entity @s armor.chest with air");
				mc.player.connection.sendCommand("time set day");
				mc.player.connection.sendCommand("gamemode creative");
				mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
				NexoConfig.get().setWavyCapesEnabled(true);
			}
			case 100 -> shot = "cape-idle";
			case 101 -> {
				mc.player.getAbilities().flying = false;
				mc.player.connection.sendCommand("tp @s ~ ~40 ~ 200 0");
			}
			// About a second and a half of falling: fast enough to have flipped.
			case 132 -> shot = "cape-falling";
			case 186 -> shot = "cape-running";
			case 187 -> NexoConfig.get().setWavyCapesEnabled(false);
			case 190 -> shot = "cape-stiff";
			case 191 -> {
				NexoConfig.get().setWavyCapesEnabled(true);
				mc.player.connection.sendCommand("item replace entity @s armor.chest with elytra");
			}
			case 230 -> shot = "cape-elytra";
			case 240 -> mc.stop();
			default -> {
			}
		}
		if (shot != null) {
			Screenshot.grab(mc.gameDirectory, "tour-" + shot + ".png", mc.gameRenderer.mainRenderTarget(), 1,
					message -> NexoMod.LOGGER.info("dev tour: {}", message.getString()));
		}
	}

	private static void coldTick(Minecraft mc) {
		// Count only while the title screen is up: on a loaded machine the splash can outlast 200 ticks.
		if (wait < 200 && !(mc.gui.screen() instanceof TitleScreen)) {
			return;
		}
		wait++;
		if (wait == 200) {
			Screenshot.grab(mc.gameDirectory, "tour-title-cold.png", mc.gameRenderer.mainRenderTarget(), 1,
					message -> NexoMod.LOGGER.info("dev tour: {}", message.getString()));
			mc.gui.setScreen(new dev.nexoclient.nexomod.screen.NexoWardrobeScreen(mc.gui.screen()));
		} else if (wait == 260) {
			Screenshot.grab(mc.gameDirectory, "tour-wardrobe-cold.png", mc.gameRenderer.mainRenderTarget(), 1,
					message -> NexoMod.LOGGER.info("dev tour: {}", message.getString()));
		} else if (wait == 280) {
			mc.stop();
		}
	}

	private static void advance(Minecraft mc) {
		wait = 0;
		stepIndex++;
		if (stepIndex == STEPS.size()) {
			NexoMod.LOGGER.info("dev tour: done");
			mc.stop();
			return;
		}
		Step step = STEPS.get(stepIndex);
		Screen screen = step.screen().get();
		NexoMod.LOGGER.info("dev tour: {} -> {}", step.name(), screen == null ? "(none, skipped)" : screen.getClass().getSimpleName());
		if (screen == null) {
			advance(mc);
			return;
		}
		mc.gui.setScreen(screen);
	}

	/** Presses the button on {@code screen} whose label is the translation {@code key}, if there is one. */
	private static void pressByKey(Screen screen, String key) {
		for (var child : screen.children()) {
			if (child instanceof net.minecraft.client.gui.components.Button button
					&& button.getMessage().getContents() instanceof TranslatableContents t && t.getKey().equals(key)) {
//#if >=26.4
				button.onPress(new net.minecraft.client.input.KeyEvent(257, 0, 0, false));
//#else
				button.onPress(new net.minecraft.client.input.KeyEvent(257, 0, 0));
//#endif
				return;
			}
		}
	}

	/** A Tactical module's config screen, found by its name key; null in the Legit build. */
	private static Screen tacticalConfig(String key) {
		for (NexoQolModules.Entry entry : NexoQolModules.entries()) {
			if (entry.name().getContents() instanceof TranslatableContents t && t.getKey().equals(key)
					&& entry.openConfig() != null) {
				return entry.openConfig().apply(null);
			}
		}
		return null;
	}
}
