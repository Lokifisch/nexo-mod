package dev.nexoclient.nexomod.screen;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.sounds.SoundSource;

/** Persisted look-and-feel settings for the menu re-skin. */
public final class NexoConfig {
	private static final Logger LOGGER = LoggerFactory.getLogger("nexomod/config");
	private static final Path PATH = FabricLoader.getInstance().getConfigDir().resolve("nexomod-appearance.properties");

	private static NexoConfig instance;

	/** Slider bounds for the bedrock hole finder's size filter, in blocks. */
	public static final int MIN_HOLE_SIZE_FLOOR = 1;
	public static final int MAX_HOLE_SIZE_CEILING = 64;

	/** Slider bounds for the tactical indicator's hearing range, in blocks. */
	public static final int MIN_TACTICAL_RANGE = 8;
	public static final int MAX_TACTICAL_RANGE = 128;

	/** Slider bounds for the zoom key's magnification. 1 would be no zoom at all. */
	public static final int ZOOM_FACTOR_MIN = 2;
	public static final int ZOOM_FACTOR_MAX = 10;

	/**
	 * Slider bounds for the light-level overlay. The radius ceiling is
	 * deliberately low: the scan is cubic in it, and 32 already means 65×65×17
	 * block reads per scan.
	 */
	public static final int LIGHT_OVERLAY_RADIUS_MIN = 4;
	public static final int LIGHT_OVERLAY_RADIUS_MAX = 32;
	/** 0 means "pitch dark only"; 15 would mark every surface in the world. */
	public static final int LIGHT_OVERLAY_THRESHOLD_MIN = 0;
	public static final int LIGHT_OVERLAY_THRESHOLD_MAX = 15;

	/** Freecam fly speed multiplier. Held sprint triples whatever this is. */
	public static final int FREECAM_SPEED_MIN = 1;
	public static final int FREECAM_SPEED_MAX = 10;
	/** Aim assist targets: 0 players, 1 hostile mobs, 2 any living entity. */
	public static final int AIM_TARGET_MODES = 3;
	/** Aim assist aim point: 0 nearest point of the hitbox, 1 head, 2 body, 3 feet. */
	public static final int AIM_POINT_MODES = 4;
	/**
	 * Aim assist stealth ladder, 0..4. Stage 0 is the raw proportional pull — the
	 * most accurate and the most obviously mechanical; each stage after it trades
	 * speed and precision for human-looking timing. The stage is only a
	 * <em>preset</em>: it writes the individual {@code aimAssist*} knobs below, and
	 * those knobs are what the module reads. Editing one of them by hand makes the
	 * slider read "Custom" without moving the handle.
	 */
	public static final int AIM_ASSIST_STEALTH_STAGES = 5;
	public static final int AIM_ASSIST_STEALTH_DEFAULT = 2;
	/** Bounds for the individual humanisation knobs. Reaction is in ticks. */
	public static final int AIM_ASSIST_REACTION_MAX_TICKS = 10;
	public static final int AIM_ASSIST_SPEED_MIN = 25;
	public static final int AIM_ASSIST_SPEED_MAX = 150;
	/**
	 * The five presets the stealth slider writes, as
	 * {@code {reactionMin, reactionMax, ramp, noise, overshoot, skip, speed, snap}}.
	 * Kept next to the knobs so a preset and the thing it means cannot drift.
	 */
	private static final int[][] AIM_ASSIST_STEALTH_PRESETS = {
			{0, 0, 100, 0, 0, 0, 100, 0},
			{0, 1, 80, 10, 0, 0, 100, 1},
			{1, 2, 65, 25, 5, 1, 95, 1},
			{2, 4, 50, 40, 12, 3, 85, 1},
			{2, 5, 45, 50, 15, 4, 75, 1},
	};
	/** Fullbright strength in percent; 100 is plain fullbright. */
	public static final int FULLBRIGHT_PERCENT_MIN = 100;
	public static final int FULLBRIGHT_PERCENT_MAX = 1500;
	/** Trajectory preview flight time in ticks. */
	public static final int TRAJECTORY_TICKS_MIN = 20;
	public static final int TRAJECTORY_TICKS_MAX = 200;
	/**
	 * Trigger bot reaction window in milliseconds, measured from the tick the
	 * target first qualifies (in reach, wanted, charge reached) to the swing.
	 * 0 swings on that same tick; the ceiling is well under a second so the
	 * window can humanise timing without costing every hit.
	 */
	public static final int TRIGGER_BOT_DELAY_FLOOR = 0;
	public static final int TRIGGER_BOT_DELAY_CEILING = 400;
	public static final int TRIGGER_BOT_DELAY_MIN_DEFAULT = 40;
	public static final int TRIGGER_BOT_DELAY_MAX_DEFAULT = 120;

	/**
	 * Slider bounds shared by the crystal and anchor auras. Range is in blocks
	 * (both the target search radius and the placement reach); delays are ticks
	 * between placement/detonation steps; max self-damage is in hearts, where 0
	 * means "ignore the safety check entirely".
	 */
	public static final int AURA_RANGE_MIN = 3;
	public static final int AURA_RANGE_MAX = 6;
	public static final int AURA_DELAY_MIN = 1;
	public static final int AURA_DELAY_MAX = 10;
	public static final int AURA_MAX_SELF_DAMAGE = 20;

	/** Shield breaker swing interval bounds, in ticks. */
	public static final int SHIELD_BREAK_COOLDOWN_MIN = 1;
	public static final int SHIELD_BREAK_COOLDOWN_MAX = 20;

	/**
	 * Sound categories the tactical indicator listens to out of the box, as a
	 * bitmask over {@code SoundSource.ordinal()}.
	 *
	 * <p>Hostile, neutral, players and blocks — the four that mean something is
	 * happening near you. Music, records, weather, ambient, voice and UI are
	 * off: they are either not positional or fire constantly, and an arrow for
	 * every raindrop is an arrow for nothing.
	 *
	 * <p>Stored as an int rather than a set of named booleans so a category
	 * added by a future Minecraft version costs no migration: an unknown ordinal
	 * simply reads as off. Built from the enum constants rather than written out
	 * as literal bits, so a reordering upstream cannot silently turn "hostile
	 * mobs" into "music".
	 */
	public static final int DEFAULT_TACTICAL_CATEGORIES = categoryMask(
			SoundSource.HOSTILE, SoundSource.NEUTRAL, SoundSource.PLAYERS, SoundSource.BLOCKS);

	private static int categoryMask(SoundSource... sources) {
		int mask = 0;
		for (SoundSource source : sources) {
			mask |= 1 << source.ordinal();
		}
		return mask;
	}

	/**
	 * {@code THEME} draws the selected theme's own effect, the launcher's pairing;
	 * the rest pick one. Starfield and matrix rain are the mod's older two.
	 */
	public enum BackgroundStyle {
		THEME(null),
		STARFIELD(null),
		MATRIX_RAIN(null),
		ENCHANT(NexoBackdrop.Effect.ENCHANT),
		RUNE_RAIN(NexoBackdrop.Effect.RAIN),
		EMBERS(NexoBackdrop.Effect.EMBERS),
		PORTAL(NexoBackdrop.Effect.PORTAL),
		SNOW(NexoBackdrop.Effect.SNOW),
		PETALS(NexoBackdrop.Effect.PETALS),
		NEBULA_VOXELS(NexoBackdrop.Effect.VOXELS),
		NEBULA_LIGHTNING(NexoBackdrop.Effect.LIGHTNING),
		NEBULA_GRID(NexoBackdrop.Effect.GRID),
		LIQUID_CHROME(NexoBackdrop.Effect.CHROME),
		OFF(NexoBackdrop.Effect.OFF);

		/** Null for the three that aren't one of the launcher's effects. */
		public final NexoBackdrop.Effect effect;

		BackgroundStyle(NexoBackdrop.Effect effect) {
			this.effect = effect;
		}

		public BackgroundStyle next() {
			BackgroundStyle[] values = values();
			return values[(ordinal() + 1) % values.length];
		}
	}

	/** RGB (no alpha) — alpha is managed per-pixel by the trail fade itself. */
	public enum MatrixColor {
		GREEN(0x00FF66),
		CYAN(0x00E5FF),
		MAGENTA(0xFF3CAC),
		VIOLET(0x9C5CFF),
		WHITE(0xE8FFF0);

		public final int rgb;

		MatrixColor(int rgb) {
			this.rgb = rgb;
		}

		public MatrixColor next() {
			MatrixColor[] values = values();
			return values[(ordinal() + 1) % values.length];
		}
	}

	public enum MatrixDensity {
		SPARSE(16),
		NORMAL(10),
		DENSE(6);

		public final int cellWidth;

		MatrixDensity(int cellWidth) {
			this.cellWidth = cellWidth;
		}

		public MatrixDensity next() {
			MatrixDensity[] values = values();
			return values[(ordinal() + 1) % values.length];
		}
	}

	/**
	 * How the armour HUD writes a piece's remaining durability.
	 *
	 * <p>{@code PERCENT} is the default because the number that matters is "how
	 * much is left" and the maximum differs per material — 250 is nearly full for
	 * netherite and nearly gone for a golden helmet. {@code VALUES} shows the raw
	 * {@code remaining/max} instead, for anyone who counts hits rather than
	 * eyeballing a fraction. {@code NONE} drops the text and leaves the icon and
	 * vanilla damage bar, which is the compact option for a horizontal bar.
	 */
	public enum ArmorDurabilityMode {
		PERCENT,
		VALUES,
		NONE
	}

	/**
	 * Whether armour pieces stack downward or run along a line. {@code HORIZONTAL}
	 * is what makes the HUD usable parked at the bottom of the screen next to the
	 * hotbar, where a six-row column would not fit.
	 */
	public enum ArmorOrientation {
		VERTICAL,
		HORIZONTAL
	}

	/**
	 * Position-obscuring preset. NONE/FULL force every obscuring feature off/on;
	 * CUSTOM defers to the individual per-feature flags. The per-feature getters
	 * ({@link #obscureCoordinatesActive()}, {@link #obscureBlockRotationActive()})
	 * resolve the preset, so callers never need to look at it directly.
	 */
	public enum ObscurePreset {
		NONE,
		FULL,
		CUSTOM
	}

	/**
	 * Fixed client-side time of day, as an offset into the 24000-tick day.
	 *
	 * <p>Purely a rendering choice — see
	 * {@code dev.nexoclient.nexomod.tactical.environment.NexoEnvironmentOverride}
	 * for why overriding the client clock cannot change gameplay.
	 */
	public enum TimeOverride {
		OFF(-1),
		SUNRISE(23000),
		DAY(1000),
		NOON(6000),
		SUNSET(12000),
		NIGHT(15000),
		MIDNIGHT(18000);

		/** Ticks into the day, or -1 for "don't touch the clock". */
		public final int dayTime;

		TimeOverride(int dayTime) {
			this.dayTime = dayTime;
		}
	}

	/** Fixed client-side weather appearance. */
	public enum WeatherOverride {
		OFF,
		CLEAR,
		RAIN,
		THUNDER
	}

	/** How far out from the player the bedrock hole finder scans, in chunks. */
	public enum BedrockHoleRadius {
		CHUNKS_4(4),
		CHUNKS_8(8),
		CHUNKS_16(16),
		CHUNKS_32(32);

		public final int chunks;

		BedrockHoleRadius(int chunks) {
			this.chunks = chunks;
		}
	}

	private boolean customMenusEnabled;
	/**
	 * Class names of screens that keep vanilla's look although {@link #customMenusEnabled} is on (exact
	 * class, no subclasses). Replaced whole on change, so the render path reads it without a lock.
	 */
	private volatile Set<String> skinOptOut = Set.of();
	private boolean customFontEnabled;
	private boolean smoothEdgesEnabled = true;
	private BackgroundStyle backgroundStyle;
	private NexoStyle.Theme theme = NexoStyle.Theme.NEXO;
	private boolean launcherSyncEnabled = true;
	private MatrixColor matrixColor;
	private MatrixDensity matrixDensity;
	private boolean discordRpcEnabled;
	private ObscurePreset obscurePreset;
	private boolean obscureCoordinatesEnabled;
	private boolean obscureBlockRotationEnabled;
	private boolean obscureBedrockFloorEnabled;
	private boolean bedrockHoleFinderEnabled;
	private BedrockHoleRadius bedrockHoleRadius = BedrockHoleRadius.CHUNKS_8;
	private int bedrockHoleMinSize = 2;
	private int bedrockHoleMaxSize = 30;
	private boolean bedrockHoleShowCoordsEnabled = true;
	private boolean bedrockHoleLabelsEnabled = true;
	private boolean bedrockHoleChatEnabled = true;
	private boolean bedrockHoleToastEnabled;
	private boolean bedrockHoleSoundEnabled = true;

	// ------------------------------------------------------------------
	// Chat (src/main — both jars)
	// ------------------------------------------------------------------
	private boolean chatHistoryEnabled;
	private boolean chatFilterEnabled = true;

	// ------------------------------------------------------------------
	// QoL overlay (src/main — both jars; see hud.NexoQolMenu)
	// ------------------------------------------------------------------
	private boolean keystrokesHudEnabled;
	private boolean cpsCounterEnabled;
	private boolean statsHudEnabled;
	/** Seconds the FPS stat's low/high/average cover: 1, 5 or 10. */
	private int fpsWindowSeconds = 5;
	private boolean potionHudEnabled;
	private boolean comboCounterEnabled;
	private boolean actionbarLogEnabled;
	private boolean pickupLogEnabled;
	private boolean inventoryHudEnabled;
	/** Default true — the panel is the existing look, and an update should not silently restyle it. */
	private boolean inventoryHudBackgroundEnabled = true;
	private boolean miniPlayerEnabled;
	/**
	 * The title screen's network cards: quick-join pings to saved servers (each
	 * sees this machine's IP, as on the multiplayer screen) and the "What's new"
	 * notes from GitHub. On by default; off sends neither.
	 */
	private boolean titleNetworkEnabled = true;
	/** The server or world's name in the window title. */
	private boolean windowTitleServerEnabled = true;
	/** The emote shop: signs this account in to Nexo's service. On unless turned off. */
	private boolean emoteShopEnabled = false;
	/** Emote sync through the relay. Tells others in the room you run Nexo. On unless turned off. */
	private boolean emoteSyncEnabled = true;
	/** Whose custom capes are shown (from the public worn list). Your own is always shown. */
	private CapeVisibility capeVisibility = CapeVisibility.EVERYONE;
	/** Cape physics: 0 off (vanilla's stiff cape), 1 calm, 2 lively. */
	private int capePhysics = 1;
	private boolean emoteSyncNoticeShown = false;
	/** /whois prints to chat instead of opening the menu. */
	private boolean whoisChatDefault = false;
	/** The emote wheel's eight slots, as emote ids; empty is an empty slot. Filled by the player in the wardrobe. */
	private final String[] emoteWheel = {"", "", "", "", "", "", "", ""};
	/** NexoSMP has been added to the server list once. Never cleared, so deleting it sticks. */
	private boolean defaultServerAdded = false;
	/** The first-run setup wizard has been shown. True until load() says otherwise, so no other path can nag. */
	private boolean setupDone = true;

	/**
	 * HUD cleaner. Every one of these defaults to false: they hide vanilla
	 * elements, so any other default would change what an existing install draws
	 * the moment it updates. The first two are only worth turning on once their
	 * Nexo replacements are on — see {@code NexoHudCleaner}.
	 */
	private boolean hideVanillaActionbar;
	private boolean hideVanillaPotionIcons;
	private boolean hideScoreboard;
	private boolean hideBossBars;

	private boolean damageNumbersEnabled;
	private boolean tntTimerEnabled;
	private boolean knockbackDisplacementEnabled;
	private boolean durabilityWarningEnabled;
	private boolean autoReconnectEnabled;
	private boolean stackCountEnabled;
	private boolean shulkerPreviewEnabled = true;
	private boolean waypointsEnabled = true;
	private boolean replayEnabled;
	private boolean containerSearchEnabled;
	private boolean oreHighlightEnabled;
	private boolean fallWarningEnabled;
	private boolean playerRadarEnabled;
	private boolean combatLogEnabled;
	/** The audit HUD: what the server actually receives from this client. */
	private boolean serverViewEnabled;
	/** Trajectory preview for the projectile in hand. */
	private boolean trajectoryEnabled;
	private int trajectoryTicks = 100;
	private boolean targetHudEnabled;
	private boolean reachDisplayEnabled;
	private boolean totemPopCounterEnabled;
	private boolean hitOverlayEnabled;
	private boolean hitboxDisplayEnabled;
	private boolean critIndicatorEnabled;
	private boolean wTapAssistEnabled;
	private boolean threatWarningEnabled;
	private boolean autoTotemEnabled;

	private boolean toggleSprintEnabled;
	private boolean toggleSneakEnabled;

	private boolean zoomEnabled;
	/** Stored as a whole number because the slider is integer-only; divided into the camera FOV. */
	private int zoomFactor = 4;
	private boolean zoomSmoothEnabled = true;
	private boolean screenshotCopyEnabled;

	private boolean crosshairEnabled;
	private dev.nexoclient.nexomod.hud.NexoCrosshair.Shape crosshairShape = dev.nexoclient.nexomod.hud.NexoCrosshair.Shape.PLUS_GAP;
	private int crosshairColor = 0x00FF66;
	private int crosshairSize = 5;
	private int crosshairThickness = 1;
	private int crosshairGap = 2;
	private boolean crosshairOutline = true;
	private boolean crosshairCooldown = true;

	/**
	 * Moved here from the "Full-jar features" block below: armor HUD started as
	 * a Tactical-only feature but only ever surfaces information already on
	 * the inventory screen, so there was no reason to keep it exclusive once
	 * it had a settings surface of its own (the QoL menu) instead of piggy-
	 * backing on the Tactical settings screen.
	 */
	private boolean armorHudEnabled;
	private int armorHudWarnPercent = 20;
	private boolean armorHudOffhandEnabled = true;
	private boolean armorHudHeldItemEnabled;
	private ArmorDurabilityMode armorHudDurabilityMode = ArmorDurabilityMode.PERCENT;
	private ArmorOrientation armorHudOrientation = ArmorOrientation.VERTICAL;

	/**
	 * The detailed armour bar — a different feature from the armor HUD above,
	 * however close the names sit. That one is a column of equipped pieces and
	 * their durability; this one replaces the ten grey shields on the vanilla
	 * HUD. The sub-toggles all default on because they only mean anything once
	 * the master is enabled, and someone who turns it on wants what it does.
	 */
	private boolean armorBarEnabled;
	private boolean armorBarMaterials = true;
	private boolean armorBarEnchants = true;
	private boolean armorBarThorns = true;
	private boolean armorBarDurability = true;
	private boolean armorBarMending = true;
	private boolean armorBarDamageFeedback = true;
	private boolean armorBarDetail = true;

	/**
	 * Whether this client publishes itself to the badge roster and shows other
	 * Nexo players' badges. On by default: a recognition network in which
	 * everyone has opted out recognises nobody.
	 */
	private boolean badgeSyncEnabled = true;
	/**
	 * The accounts this installation believes are in the roster. Persisted
	 * rather than inferred, so that switching the setting off still removes
	 * them later even if the game happened to be offline at the time.
	 *
	 * <p>Keyed by account and not one flag, because registration is per account
	 * while this file is per instance. As a single boolean, the first account
	 * to register made every later one look already-done: a second account
	 * launched from the same instance — or picked in Nexo's own account
	 * switcher — silently never registered and stayed invisible to everyone.
	 *
	 * <p>The value is <em>when</em> it last registered, in epoch seconds, not
	 * merely that it did. Registration is what refreshes the service's
	 * `last_seen`, and the roster drops an account that has not been seen in
	 * sixty days — so a build that registered once and never again would have
	 * every one of its players silently vanish two months later while they were
	 * still playing daily. It re-registers once a day instead; the service
	 * overwrites a single timestamp, so this costs it no extra storage and
	 * keeps no history.
	 */
	private final Map<UUID, Long> badgeSyncRegisteredAccounts = new ConcurrentHashMap<>();

	// ------------------------------------------------------------------
	// Full-jar features
	// ------------------------------------------------------------------
	//
	// These live here, in src/main, for the same reason the bedrock-hole
	// settings above do: NexoConfig is one properties file and one loader, and
	// splitting it per variant would mean two files, two save paths and a merge
	// question nobody has an answer for. What must not cross the line is *code*
	// — the screens that edit these are in src/full and reach the hub through
	// NexoExtraCategories, so the light jar has the fields and no way to see or
	// use them.
	private boolean tacticalEnabled;
	private int tacticalRange = 48;
	private int tacticalCategoryMask = DEFAULT_TACTICAL_CATEGORIES;
	private boolean tacticalLabelsEnabled = true;
	private TimeOverride timeOverride = TimeOverride.OFF;
	private WeatherOverride weatherOverride = WeatherOverride.OFF;
	private boolean chunkHistoryEnabled;
	/** Look the server up in the community seed list on join. On by default: it is the point of the Seed Index. */
	private boolean seedDatabaseEnabled = true;
	private boolean chunkBorderOverlayEnabled;
	private boolean lightOverlayEnabled;
	private int lightOverlayRadius = 16;
	private int lightOverlayThreshold = 0;
	private boolean lightOverlayShowSafe;
	private boolean freecamEnabled;
	private int freecamSpeed = 2;
	private boolean aimAssistEnabled;
	private int aimAssistStrength = 30;
	private int aimAssistFov = 60;
	private int aimAssistRange = 4;
	private int aimAssistTargets;
	private int aimAssistPoint;
	private int aimAssistStealth = AIM_ASSIST_STEALTH_DEFAULT;
	private int aimAssistReactionMin = 1;
	private int aimAssistReactionMax = 2;
	private int aimAssistRamp = 65;
	private int aimAssistNoise = 25;
	private int aimAssistOvershoot = 5;
	private int aimAssistSkip = 1;
	private int aimAssistSpeed = 95;
	private boolean aimAssistSnap = true;
	private boolean rangeIndicatorEnabled;
	private boolean triggerBotEnabled;
	private int triggerBotTargets;
	private int triggerBotCharge = 90;
	private int triggerBotDelayMin = TRIGGER_BOT_DELAY_MIN_DEFAULT;
	private int triggerBotDelayMax = TRIGGER_BOT_DELAY_MAX_DEFAULT;
	private boolean aimAssistOnlyAttacking = true;
	private boolean fullbrightEnabled;
	private int fullbrightPercent = 100;
	private boolean macroTriggersEnabled;

	private boolean crystalAuraEnabled;
	private int crystalAuraRange = 4;
	private int crystalAuraTargets;
	private int crystalAuraPlaceDelay = 1;
	private int crystalAuraBreakDelay = 1;
	private int crystalAuraMaxSelfDamage = 4;
	private boolean anchorAuraEnabled;
	private int anchorAuraRange = 4;
	private int anchorAuraTargets;
	private int anchorAuraDelay = 1;
	private int anchorAuraMaxSelfDamage = 4;

	private boolean shieldBreakerEnabled;
	private int shieldBreakerCooldown = 4;

	private NexoConfig(boolean customMenusEnabled, boolean customFontEnabled, BackgroundStyle backgroundStyle, MatrixColor matrixColor, MatrixDensity matrixDensity, boolean discordRpcEnabled, ObscurePreset obscurePreset, boolean obscureCoordinatesEnabled, boolean obscureBlockRotationEnabled, boolean obscureBedrockFloorEnabled) {
		this.customMenusEnabled = customMenusEnabled;
		this.customFontEnabled = customFontEnabled;
		this.backgroundStyle = backgroundStyle;
		this.matrixColor = matrixColor;
		this.matrixDensity = matrixDensity;
		this.discordRpcEnabled = discordRpcEnabled;
		this.obscurePreset = obscurePreset;
		this.obscureCoordinatesEnabled = obscureCoordinatesEnabled;
		this.obscureBlockRotationEnabled = obscureBlockRotationEnabled;
		this.obscureBedrockFloorEnabled = obscureBedrockFloorEnabled;
	}

	public static synchronized NexoConfig get() {
		if (instance == null) {
			instance = load();
		}
		return instance;
	}

	public boolean customMenusEnabled() {
		return customMenusEnabled;
	}

	public void setCustomMenusEnabled(boolean enabled) {
		this.customMenusEnabled = enabled;
		save();
	}

	/** True when this screen class name is on the "keep vanilla" list. Cheap enough for per-widget, per-frame use. */
	public boolean skinOptedOut(String screenClassName) {
		Set<String> out = skinOptOut;
		return !out.isEmpty() && out.contains(screenClassName);
	}

	public void setSkinOptOut(java.util.Collection<String> classNames, boolean optedOut) {
		Set<String> next = new java.util.TreeSet<>(skinOptOut);
		if (optedOut ? next.addAll(classNames) : next.removeAll(classNames)) {
			skinOptOut = Set.copyOf(next);
			save();
		}
	}

	public boolean smoothEdgesEnabled() {
		return smoothEdgesEnabled;
	}

	public void setSmoothEdgesEnabled(boolean enabled) {
		this.smoothEdgesEnabled = enabled;
		save();
	}

	public boolean customFontEnabled() {
		return customFontEnabled;
	}

	public void setCustomFontEnabled(boolean enabled) {
		this.customFontEnabled = enabled;
		save();
	}

	public BackgroundStyle backgroundStyle() {
		return backgroundStyle;
	}

	public void setBackgroundStyle(BackgroundStyle style) {
		this.backgroundStyle = style;
		save();
	}

	public NexoStyle.Theme theme() {
		return theme;
	}

	public void setTheme(NexoStyle.Theme theme) {
		this.theme = theme;
		// NexoLauncherAppearance decides the colours, sync or not; the next menu frame applies them.
		NexoLauncherAppearance.invalidate();
		NexoLauncherAppearance.applyColors();
		save();
	}

	/** Follow the Nexo launcher's theme and background, when it started the game. */
	public boolean launcherSyncEnabled() {
		return launcherSyncEnabled;
	}

	public void setLauncherSyncEnabled(boolean enabled) {
		this.launcherSyncEnabled = enabled;
		NexoLauncherAppearance.invalidate();
		save();
	}

	public MatrixColor matrixColor() {
		return matrixColor;
	}

	public void setMatrixColor(MatrixColor color) {
		this.matrixColor = color;
		save();
	}

	public MatrixDensity matrixDensity() {
		return matrixDensity;
	}

	public void setMatrixDensity(MatrixDensity density) {
		this.matrixDensity = density;
		save();
	}

	public boolean discordRpcEnabled() {
		return discordRpcEnabled;
	}

	public void setDiscordRpcEnabled(boolean enabled) {
		this.discordRpcEnabled = enabled;
		save();
	}

	public ObscurePreset obscurePreset() {
		return obscurePreset;
	}

	public void setObscurePreset(ObscurePreset preset) {
		this.obscurePreset = preset;
		save();
	}

	/** The stored CUSTOM-mode flag; use {@link #obscureCoordinatesActive()} to know whether the feature is on. */
	public boolean obscureCoordinatesEnabled() {
		return obscureCoordinatesEnabled;
	}

	public void setObscureCoordinatesEnabled(boolean enabled) {
		this.obscureCoordinatesEnabled = enabled;
		save();
	}

	/** The stored CUSTOM-mode flag; use {@link #obscureBlockRotationActive()} to know whether the feature is on. */
	public boolean obscureBlockRotationEnabled() {
		return obscureBlockRotationEnabled;
	}

	public void setObscureBlockRotationEnabled(boolean enabled) {
		this.obscureBlockRotationEnabled = enabled;
		save();
	}

	/** Whether F3 coordinates are obscured, after resolving the preset. */
	public boolean obscureCoordinatesActive() {
		return switch (obscurePreset) {
			case NONE -> false;
			case FULL -> true;
			case CUSTOM -> obscureCoordinatesEnabled;
		};
	}

	/** Whether block model randomization is re-seeded from fake coordinates, after resolving the preset. */
	public boolean obscureBlockRotationActive() {
		return switch (obscurePreset) {
			case NONE -> false;
			case FULL -> true;
			case CUSTOM -> obscureBlockRotationEnabled;
		};
	}

	/** The stored CUSTOM-mode flag; use {@link #obscureBedrockFloorActive()} to know whether the feature is on. */
	public boolean obscureBedrockFloorEnabled() {
		return obscureBedrockFloorEnabled;
	}

	public void setObscureBedrockFloorEnabled(boolean enabled) {
		this.obscureBedrockFloorEnabled = enabled;
		save();
	}

	/** Whether deep blocks render as bedrock (anti bedrock-pattern-matching), after resolving the preset. */
	public boolean obscureBedrockFloorActive() {
		return switch (obscurePreset) {
			case NONE -> false;
			case FULL -> true;
			case CUSTOM -> obscureBedrockFloorEnabled;
		};
	}

	public boolean bedrockHoleFinderEnabled() {
		return bedrockHoleFinderEnabled;
	}

	public void setBedrockHoleFinderEnabled(boolean enabled) {
		this.bedrockHoleFinderEnabled = enabled;
		save();
	}

	public BedrockHoleRadius bedrockHoleRadius() {
		return bedrockHoleRadius;
	}

	public void setBedrockHoleRadius(BedrockHoleRadius radius) {
		this.bedrockHoleRadius = radius;
		save();
	}

	/** Smallest pocket, in blocks, still worth reporting. */
	public int bedrockHoleMinSize() {
		return bedrockHoleMinSize;
	}

	/** Setting a minimum above the maximum pushes the maximum up with it, so the range can never be empty. */
	public void setBedrockHoleMinSize(int minSize) {
		this.bedrockHoleMinSize = Math.clamp(minSize, MIN_HOLE_SIZE_FLOOR, MAX_HOLE_SIZE_CEILING);
		this.bedrockHoleMaxSize = Math.max(bedrockHoleMaxSize, bedrockHoleMinSize);
		save();
	}

	/** Largest pocket still counted as a hole; a connected region bigger than this is ordinary rock. */
	public int bedrockHoleMaxSize() {
		return bedrockHoleMaxSize;
	}

	public void setBedrockHoleMaxSize(int maxSize) {
		this.bedrockHoleMaxSize = Math.clamp(maxSize, MIN_HOLE_SIZE_FLOOR, MAX_HOLE_SIZE_CEILING);
		this.bedrockHoleMinSize = Math.min(bedrockHoleMinSize, bedrockHoleMaxSize);
		save();
	}

	/** Whether found holes' coordinates appear in chat and toasts — off is the streaming-safe setting. */
	public boolean bedrockHoleShowCoordsEnabled() {
		return bedrockHoleShowCoordsEnabled;
	}

	public void setBedrockHoleShowCoordsEnabled(boolean enabled) {
		this.bedrockHoleShowCoordsEnabled = enabled;
		save();
	}

	/**
	 * Whether a find notification may name coordinates: the explicit setting, and
	 * never while {@link #obscureCoordinatesActive() F3 coordinates are obscured} —
	 * printing a real position to chat would hand back exactly what that feature
	 * exists to withhold.
	 */
	public boolean bedrockHoleCoordsVisible() {
		return bedrockHoleShowCoordsEnabled && !obscureCoordinatesActive();
	}

	public boolean bedrockHoleLabelsEnabled() {
		return bedrockHoleLabelsEnabled;
	}

	public void setBedrockHoleLabelsEnabled(boolean enabled) {
		this.bedrockHoleLabelsEnabled = enabled;
		save();
	}

	public boolean bedrockHoleChatEnabled() {
		return bedrockHoleChatEnabled;
	}

	public void setBedrockHoleChatEnabled(boolean enabled) {
		this.bedrockHoleChatEnabled = enabled;
		save();
	}

	public boolean bedrockHoleToastEnabled() {
		return bedrockHoleToastEnabled;
	}

	public void setBedrockHoleToastEnabled(boolean enabled) {
		this.bedrockHoleToastEnabled = enabled;
		save();
	}

	public boolean bedrockHoleSoundEnabled() {
		return bedrockHoleSoundEnabled;
	}

	public void setBedrockHoleSoundEnabled(boolean enabled) {
		this.bedrockHoleSoundEnabled = enabled;
		save();
	}

	/** Whether any of the three find notifications (chat, toast, sound) is on. */
	public boolean bedrockHoleNotifyEnabled() {
		return bedrockHoleChatEnabled || bedrockHoleToastEnabled || bedrockHoleSoundEnabled;
	}

	// ------------------------------------------------------------------
	// Chat
	// ------------------------------------------------------------------

	/**
	 * Whether incoming chat is written to the local history database.
	 *
	 * <p>Defaults to <b>off</b>. Everything else in this file changes how the
	 * player's own client looks or behaves; this one writes down what other
	 * people said, and turning that on is a decision to ask for rather than to
	 * make on someone's behalf — even though the file never leaves the machine.
	 */
	public boolean chatHistoryEnabled() {
		return chatHistoryEnabled;
	}

	public void setChatHistoryEnabled(boolean enabled) {
		this.chatHistoryEnabled = enabled;
		save();
	}

	/** Whether the pattern list is applied to incoming chat. Harmless with no patterns, so it defaults on. */
	public boolean chatFilterEnabled() {
		return chatFilterEnabled;
	}

	public void setChatFilterEnabled(boolean enabled) {
		this.chatFilterEnabled = enabled;
		save();
	}

	// ------------------------------------------------------------------
	// Badge sync
	// ------------------------------------------------------------------

	public boolean badgeSyncEnabled() {
		return badgeSyncEnabled;
	}

	public void setBadgeSyncEnabled(boolean enabled) {
		this.badgeSyncEnabled = enabled;
		save();
		// Applies the change now — leaving the account in the roster until the
		// next restart would make "off" mean nothing to everyone else.
		dev.nexoclient.nexomod.badge.NexoBadges.onSettingChanged(enabled);
	}

	public boolean badgeSyncRegistered(UUID account) {
		return badgeSyncRegisteredAccounts.containsKey(account);
	}

	/**
	 * When this account last registered, in epoch seconds, or 0 if never.
	 *
	 * <p>Zero is also what an entry written by 0.6.1 reads as, because that
	 * build recorded only that an account was registered and not when — so
	 * upgrading re-registers everyone once, which is what puts them back on a
	 * clock instead of drifting towards being pruned.
	 */
	public long badgeSyncRegisteredAt(UUID account) {
		return badgeSyncRegisteredAccounts.getOrDefault(account, 0L);
	}

	public void setBadgeSyncRegistered(UUID account, boolean registered) {
		boolean changed = registered
				? !Long.valueOf(nowSeconds()).equals(
						badgeSyncRegisteredAccounts.put(account, nowSeconds()))
				: badgeSyncRegisteredAccounts.remove(account) != null;
		if (changed) {
			save();
		}
	}

	private static long nowSeconds() {
		return System.currentTimeMillis() / 1000L;
	}

	/** The accounts still believed to be in the roster, for the opt-out sweep. */
	public Set<UUID> badgeSyncRegisteredAccounts() {
		return Set.copyOf(badgeSyncRegisteredAccounts.keySet());
	}

	// ------------------------------------------------------------------
	// QoL overlay
	// ------------------------------------------------------------------

	public boolean keystrokesHudEnabled() {
		return keystrokesHudEnabled;
	}

	public void setKeystrokesHudEnabled(boolean enabled) {
		this.keystrokesHudEnabled = enabled;
		save();
	}

	public boolean cpsCounterEnabled() {
		return cpsCounterEnabled;
	}

	public void setCpsCounterEnabled(boolean enabled) {
		this.cpsCounterEnabled = enabled;
		save();
	}

	public int fpsWindowSeconds() {
		return fpsWindowSeconds;
	}

	public void setFpsWindowSeconds(int seconds) {
		this.fpsWindowSeconds = seconds;
		save();
	}

	public boolean statsHudEnabled() {
		return statsHudEnabled;
	}

	public void setStatsHudEnabled(boolean enabled) {
		this.statsHudEnabled = enabled;
		save();
	}

	public boolean potionHudEnabled() {
		return potionHudEnabled;
	}

	public void setPotionHudEnabled(boolean enabled) {
		this.potionHudEnabled = enabled;
		save();
	}

	public boolean comboCounterEnabled() {
		return comboCounterEnabled;
	}

	public void setComboCounterEnabled(boolean enabled) {
		this.comboCounterEnabled = enabled;
		save();
	}

	public boolean actionbarLogEnabled() {
		return actionbarLogEnabled;
	}

	public void setActionbarLogEnabled(boolean enabled) {
		this.actionbarLogEnabled = enabled;
		save();
	}

	public boolean pickupLogEnabled() {
		return pickupLogEnabled;
	}

	public void setPickupLogEnabled(boolean enabled) {
		this.pickupLogEnabled = enabled;
		save();
	}

	public boolean inventoryHudEnabled() {
		return inventoryHudEnabled;
	}

	public void setInventoryHudEnabled(boolean enabled) {
		this.inventoryHudEnabled = enabled;
		save();
	}

	public boolean miniPlayerEnabled() {
		return miniPlayerEnabled;
	}

	public boolean emoteShopEnabled() {
		return emoteShopEnabled;
	}

	public void setEmoteShopEnabled(boolean enabled) {
		this.emoteShopEnabled = enabled;
		save();
	}

	public boolean defaultServerAdded() {
		return defaultServerAdded;
	}

	public void markDefaultServerAdded() {
		defaultServerAdded = true;
		save();
	}

	/** Whether the first-run setup wizard has been shown. See {@link NexoSetupLogic} for who counts as done. */
	public boolean setupDone() {
		return setupDone;
	}

	public void markSetupDone() {
		if (!setupDone) {
			setupDone = true;
			save();
		}
	}

	/** Which crosshair preset the knobs sit on, or -1 for Custom. */
	public int crosshairPreset() {
		return NexoPresets.CROSSHAIR.match(new int[] {crosshairShape.ordinal(), crosshairColor, crosshairSize,
				crosshairThickness, crosshairGap, crosshairOutline ? 1 : 0, crosshairCooldown ? 1 : 0});
	}

	/** Writes preset {@code index}'s knobs into the crosshair settings. Does not switch the crosshair on. */
	public void applyCrosshairPreset(int index) {
		int[] p = NexoPresets.CROSSHAIR.knobs(index);
		crosshairShape = dev.nexoclient.nexomod.hud.NexoCrosshair.Shape.values()[p[0]];
		crosshairColor = p[1];
		crosshairSize = p[2];
		crosshairThickness = p[3];
		crosshairGap = p[4];
		crosshairOutline = p[5] != 0;
		crosshairCooldown = p[6] != 0;
		save();
	}

	/** Which armour HUD preset the knobs sit on, or -1 for Custom. */
	public int armorHudPreset() {
		return NexoPresets.ARMOR_HUD.match(new int[] {armorHudOrientation.ordinal(), armorHudOffhandEnabled ? 1 : 0,
				armorHudHeldItemEnabled ? 1 : 0, armorHudDurabilityMode.ordinal(), armorHudWarnPercent});
	}

	/** Writes preset {@code index}'s knobs into the armour HUD settings. Does not switch the HUD on. */
	public void applyArmorHudPreset(int index) {
		int[] p = NexoPresets.ARMOR_HUD.knobs(index);
		ArmorOrientation orientation = ArmorOrientation.values()[p[0]];
		if (orientation != armorHudOrientation) {
			// The nominal box swaps its axes with the orientation, so a saved position would land somewhere arbitrary.
			dev.nexoclient.nexomod.hud.NexoHudLayout.get().reset(dev.nexoclient.nexomod.hud.NexoHudLayout.Element.ARMOR);
		}
		armorHudOrientation = orientation;
		armorHudOffhandEnabled = p[1] != 0;
		armorHudHeldItemEnabled = p[2] != 0;
		armorHudDurabilityMode = ArmorDurabilityMode.values()[p[3]];
		armorHudWarnPercent = p[4];
		save();
	}

	public boolean emoteSyncNoticeShown() {
		return emoteSyncNoticeShown;
	}

	public void markEmoteSyncNoticeShown() {
		emoteSyncNoticeShown = true;
		save();
	}

	public String[] emoteWheel() {
		return emoteWheel.clone();
	}

	public void setEmoteWheel(String[] slots) {
		for (int i = 0; i < emoteWheel.length; i++) {
			emoteWheel[i] = i < slots.length && slots[i] != null ? slots[i] : "";
		}
		save();
	}

	public boolean whoisChatDefault() {
		return whoisChatDefault;
	}

	public void setWhoisChatDefault(boolean chat) {
		this.whoisChatDefault = chat;
		save();
	}

	/** Whose custom capes this player sees. Their own cape is not affected; "No one" also stops the roster download. */
	public enum CapeVisibility {
		EVERYONE,
		NO_ONE;

		public CapeVisibility next() {
			return values()[(ordinal() + 1) % values().length];
		}
	}

	public CapeVisibility capeVisibility() {
		return capeVisibility;
	}

	public void setCapeVisibility(CapeVisibility visibility) {
		this.capeVisibility = visibility;
		save();
	}

	/** Other players' custom capes are shown. */
	public boolean showOthersCapes() {
		return capeVisibility == CapeVisibility.EVERYONE;
	}

	public static final String[] CAPE_PHYSICS = {"Off", "Calm", "Lively"};

	public int capePhysics() {
		return capePhysics;
	}

	public void setCapePhysics(int level) {
		this.capePhysics = Math.floorMod(level, CAPE_PHYSICS.length);
		save();
	}

	public boolean wavyCapesEnabled() {
		return capePhysics != 0;
	}

	public void setWavyCapesEnabled(boolean enabled) {
		this.capePhysics = enabled ? Math.max(1, capePhysics) : 0;
		save();
	}

	public boolean emoteSyncEnabled() {
		return emoteSyncEnabled;
	}

	public void setEmoteSyncEnabled(boolean enabled) {
		this.emoteSyncEnabled = enabled;
		save();
	}

	public boolean windowTitleServerEnabled() {
		return windowTitleServerEnabled;
	}

	public void setWindowTitleServerEnabled(boolean enabled) {
		this.windowTitleServerEnabled = enabled;
		save();
	}

	public boolean titleNetworkEnabled() {
		return titleNetworkEnabled;
	}

	public void setTitleNetworkEnabled(boolean enabled) {
		this.titleNetworkEnabled = enabled;
		save();
	}

	public void setMiniPlayerEnabled(boolean enabled) {
		this.miniPlayerEnabled = enabled;
		save();
	}

	public boolean inventoryHudBackgroundEnabled() {
		return inventoryHudBackgroundEnabled;
	}

	public void setInventoryHudBackgroundEnabled(boolean enabled) {
		this.inventoryHudBackgroundEnabled = enabled;
		save();
	}

	public boolean hideVanillaActionbar() {
		return hideVanillaActionbar;
	}

	public void setHideVanillaActionbar(boolean hide) {
		this.hideVanillaActionbar = hide;
		save();
	}

	public boolean hideVanillaPotionIcons() {
		return hideVanillaPotionIcons;
	}

	public void setHideVanillaPotionIcons(boolean hide) {
		this.hideVanillaPotionIcons = hide;
		save();
	}

	public boolean hideScoreboard() {
		return hideScoreboard;
	}

	public void setHideScoreboard(boolean hide) {
		this.hideScoreboard = hide;
		save();
	}

	public boolean hideBossBars() {
		return hideBossBars;
	}

	public void setHideBossBars(boolean hide) {
		this.hideBossBars = hide;
		save();
	}

	/** Whether the HUD cleaner is hiding anything at all — drives its QoL row's on/off tint. */
	public boolean hudCleanerActive() {
		return hideVanillaActionbar || hideVanillaPotionIcons || hideScoreboard || hideBossBars;
	}

	/**
	 * All four hide toggles at once, for the QoL row's pill — that row shows one
	 * on/off state derived from four settings, so the pill has to write all four
	 * or it could not honour what it displays. Saves once rather than four times.
	 */
	public void setHudCleanerAll(boolean hide) {
		this.hideVanillaActionbar = hide;
		this.hideVanillaPotionIcons = hide;
		this.hideScoreboard = hide;
		this.hideBossBars = hide;
		save();
	}

	public boolean targetHudEnabled() {
		return targetHudEnabled;
	}

	public void setTargetHudEnabled(boolean enabled) {
		this.targetHudEnabled = enabled;
		save();
	}

	public boolean reachDisplayEnabled() {
		return reachDisplayEnabled;
	}

	public void setReachDisplayEnabled(boolean enabled) {
		this.reachDisplayEnabled = enabled;
		save();
	}

	public boolean totemPopCounterEnabled() {
		return totemPopCounterEnabled;
	}

	public void setTotemPopCounterEnabled(boolean enabled) {
		this.totemPopCounterEnabled = enabled;
		save();
	}

	public boolean hitOverlayEnabled() {
		return hitOverlayEnabled;
	}

	public void setHitOverlayEnabled(boolean enabled) {
		this.hitOverlayEnabled = enabled;
		save();
	}

	public boolean hitboxDisplayEnabled() {
		return hitboxDisplayEnabled;
	}

	public void setHitboxDisplayEnabled(boolean enabled) {
		this.hitboxDisplayEnabled = enabled;
		save();
	}

	public boolean critIndicatorEnabled() {
		return critIndicatorEnabled;
	}

	public void setCritIndicatorEnabled(boolean enabled) {
		this.critIndicatorEnabled = enabled;
		save();
	}

	public boolean wTapAssistEnabled() {
		return wTapAssistEnabled;
	}

	public void setWTapAssistEnabled(boolean enabled) {
		this.wTapAssistEnabled = enabled;
		save();
	}

	public boolean threatWarningEnabled() {
		return threatWarningEnabled;
	}

	public void setThreatWarningEnabled(boolean enabled) {
		this.threatWarningEnabled = enabled;
		save();
	}

	public boolean autoTotemEnabled() {
		return autoTotemEnabled;
	}

	public void setAutoTotemEnabled(boolean enabled) {
		this.autoTotemEnabled = enabled;
		save();
	}

	public boolean durabilityWarningEnabled() {
		return durabilityWarningEnabled;
	}

	public void setDurabilityWarningEnabled(boolean enabled) {
		this.durabilityWarningEnabled = enabled;
		save();
	}

	public boolean autoReconnectEnabled() {
		return autoReconnectEnabled;
	}

	public void setAutoReconnectEnabled(boolean enabled) {
		this.autoReconnectEnabled = enabled;
		save();
	}

	public boolean stackCountEnabled() {
		return stackCountEnabled;
	}

	public boolean replayEnabled() {
		return replayEnabled;
	}

	public void setReplayEnabled(boolean enabled) {
		this.replayEnabled = enabled;
		save();
	}

	public boolean waypointsEnabled() {
		return waypointsEnabled;
	}

	public void setWaypointsEnabled(boolean enabled) {
		this.waypointsEnabled = enabled;
		save();
	}

	/** Forced off: Shulker Preview is unfinished and kept out of the release. Remove the constant to bring it back. */
	public boolean shulkerPreviewEnabled() {
		return false && shulkerPreviewEnabled;
	}

	public void setShulkerPreviewEnabled(boolean enabled) {
		this.shulkerPreviewEnabled = enabled;
		save();
	}

	public void setStackCountEnabled(boolean enabled) {
		this.stackCountEnabled = enabled;
		save();
	}

	public boolean containerSearchEnabled() {
		return containerSearchEnabled;
	}

	public void setContainerSearchEnabled(boolean enabled) {
		this.containerSearchEnabled = enabled;
		save();
	}

	public boolean oreHighlightEnabled() {
		return oreHighlightEnabled;
	}

	public void setOreHighlightEnabled(boolean enabled) {
		this.oreHighlightEnabled = enabled;
		save();
	}

	public boolean fallWarningEnabled() {
		return fallWarningEnabled;
	}

	public void setFallWarningEnabled(boolean enabled) {
		this.fallWarningEnabled = enabled;
		save();
	}

	public boolean playerRadarEnabled() {
		return playerRadarEnabled;
	}

	public void setPlayerRadarEnabled(boolean enabled) {
		this.playerRadarEnabled = enabled;
		save();
	}

	public boolean combatLogEnabled() {
		return combatLogEnabled;
	}

	public void setCombatLogEnabled(boolean enabled) {
		this.combatLogEnabled = enabled;
		save();
	}

	public boolean serverViewEnabled() {
		return serverViewEnabled;
	}

	public void setServerViewEnabled(boolean enabled) {
		this.serverViewEnabled = enabled;
		save();
	}

	public boolean trajectoryEnabled() {
		return trajectoryEnabled;
	}

	public void setTrajectoryEnabled(boolean enabled) {
		this.trajectoryEnabled = enabled;
		save();
	}

	/** How many ticks of flight the trajectory preview simulates before giving up. */
	public int trajectoryTicks() {
		return trajectoryTicks;
	}

	public void setTrajectoryTicks(int value) {
		this.trajectoryTicks = Math.clamp(value, TRAJECTORY_TICKS_MIN, TRAJECTORY_TICKS_MAX);
		save();
	}

	public boolean knockbackDisplacementEnabled() {
		return knockbackDisplacementEnabled;
	}

	public void setKnockbackDisplacementEnabled(boolean enabled) {
		this.knockbackDisplacementEnabled = enabled;
		save();
	}

	public boolean tntTimerEnabled() {
		return tntTimerEnabled;
	}

	public void setTntTimerEnabled(boolean enabled) {
		this.tntTimerEnabled = enabled;
		save();
	}

	public boolean damageNumbersEnabled() {
		return damageNumbersEnabled;
	}

	public void setDamageNumbersEnabled(boolean enabled) {
		this.damageNumbersEnabled = enabled;
		save();
	}

	public boolean toggleSprintEnabled() {
		return toggleSprintEnabled;
	}

	public void setToggleSprintEnabled(boolean enabled) {
		this.toggleSprintEnabled = enabled;
		save();
	}

	public boolean toggleSneakEnabled() {
		return toggleSneakEnabled;
	}

	public void setToggleSneakEnabled(boolean enabled) {
		this.toggleSneakEnabled = enabled;
		save();
	}

	public boolean zoomEnabled() {
		return zoomEnabled;
	}

	public void setZoomEnabled(boolean enabled) {
		this.zoomEnabled = enabled;
		save();
	}

	public int zoomFactor() {
		return zoomFactor;
	}

	public void setZoomFactor(int factor) {
		this.zoomFactor = Math.clamp(factor, ZOOM_FACTOR_MIN, ZOOM_FACTOR_MAX);
		save();
	}

	public boolean screenshotCopyEnabled() {
		return screenshotCopyEnabled;
	}

	public void setScreenshotCopyEnabled(boolean enabled) {
		this.screenshotCopyEnabled = enabled;
		save();
	}

	public boolean zoomSmoothEnabled() {
		return zoomSmoothEnabled;
	}

	public void setZoomSmoothEnabled(boolean enabled) {
		this.zoomSmoothEnabled = enabled;
		save();
	}

	public boolean crosshairEnabled() { return crosshairEnabled; }
	public void setCrosshairEnabled(boolean v) { crosshairEnabled = v; save(); }
	public dev.nexoclient.nexomod.hud.NexoCrosshair.Shape crosshairShape() { return crosshairShape; }
	public void setCrosshairShape(dev.nexoclient.nexomod.hud.NexoCrosshair.Shape v) { crosshairShape = v; save(); }
	/** 0xRRGGBB. */
	public int crosshairColor() { return crosshairColor; }
	public void setCrosshairColor(int v) { crosshairColor = v & 0xFFFFFF; save(); }
	public int crosshairSize() { return crosshairSize; }
	public void setCrosshairSize(int v) { crosshairSize = Math.clamp(v, 1, 20); save(); }
	public int crosshairThickness() { return crosshairThickness; }
	public void setCrosshairThickness(int v) { crosshairThickness = Math.clamp(v, 1, 6); save(); }
	public int crosshairGap() { return crosshairGap; }
	public void setCrosshairGap(int v) { crosshairGap = Math.clamp(v, 0, 12); save(); }
	public boolean crosshairCooldown() { return crosshairCooldown; }
	public void setCrosshairCooldown(boolean v) { crosshairCooldown = v; save(); }
	public boolean crosshairOutline() { return crosshairOutline; }
	public void setCrosshairOutline(boolean v) { crosshairOutline = v; save(); }

	// ------------------------------------------------------------------
	// Tactical sound indicator (full jar only)
	// ------------------------------------------------------------------

	public boolean tacticalEnabled() {
		return tacticalEnabled;
	}

	public void setTacticalEnabled(boolean enabled) {
		this.tacticalEnabled = enabled;
		save();
	}

	/** How far away a sound can be and still produce an indicator, in blocks. */
	public int tacticalRange() {
		return tacticalRange;
	}

	public void setTacticalRange(int range) {
		this.tacticalRange = Math.clamp(range, MIN_TACTICAL_RANGE, MAX_TACTICAL_RANGE);
		save();
	}

	/** Bitmask over {@code SoundSource.ordinal()}; see {@link #DEFAULT_TACTICAL_CATEGORIES}. */
	public int tacticalCategoryMask() {
		return tacticalCategoryMask;
	}

	public boolean tacticalCategoryEnabled(SoundSource source) {
		return (tacticalCategoryMask & (1 << source.ordinal())) != 0;
	}

	public void setTacticalCategoryEnabled(SoundSource source, boolean enabled) {
		int bit = 1 << source.ordinal();
		this.tacticalCategoryMask = enabled ? (tacticalCategoryMask | bit) : (tacticalCategoryMask & ~bit);
		save();
	}

	/** Whether each indicator carries the sound's subtitle text, the way vanilla subtitles do. */
	public boolean tacticalLabelsEnabled() {
		return tacticalLabelsEnabled;
	}

	public void setTacticalLabelsEnabled(boolean enabled) {
		this.tacticalLabelsEnabled = enabled;
		save();
	}

	// ------------------------------------------------------------------
	// Detailed armour bar (src/main — both jars; see hud.NexoArmorBar)
	// ------------------------------------------------------------------

	public boolean armorBarEnabled() {
		return armorBarEnabled;
	}

	public void setArmorBarEnabled(boolean enabled) {
		this.armorBarEnabled = enabled;
		save();
	}

	/** Colour each icon by what the armour is made of, rather than all grey. */
	public boolean armorBarMaterials() {
		return armorBarMaterials;
	}

	public void setArmorBarMaterials(boolean enabled) {
		this.armorBarMaterials = enabled;
		save();
	}

	/** The Protection-family aura. */
	public boolean armorBarEnchants() {
		return armorBarEnchants;
	}

	public void setArmorBarEnchants(boolean enabled) {
		this.armorBarEnchants = enabled;
		save();
	}

	public boolean armorBarThorns() {
		return armorBarThorns;
	}

	public void setArmorBarThorns(boolean enabled) {
		this.armorBarThorns = enabled;
		save();
	}

	/** Red pulse over the icons a nearly-broken piece is paying for. */
	public boolean armorBarDurability() {
		return armorBarDurability;
	}

	public void setArmorBarDurability(boolean enabled) {
		this.armorBarDurability = enabled;
		save();
	}

	public boolean armorBarMending() {
		return armorBarMending;
	}

	public void setArmorBarMending(boolean enabled) {
		this.armorBarMending = enabled;
		save();
	}

	/** React to a hit in the colour of whatever caused it. */
	public boolean armorBarDamageFeedback() {
		return armorBarDamageFeedback;
	}

	public void setArmorBarDamageFeedback(boolean enabled) {
		this.armorBarDamageFeedback = enabled;
		save();
	}

	/** Enchantment sheen and armour-trim colours — the two "this piece is special" hints. */
	public boolean armorBarDetail() {
		return armorBarDetail;
	}

	public void setArmorBarDetail(boolean enabled) {
		this.armorBarDetail = enabled;
		save();
	}

	// ------------------------------------------------------------------
	// Smart armor HUD (src/main — both jars; see hud.NexoArmorHud)
	// ------------------------------------------------------------------

	public boolean armorHudEnabled() {
		return armorHudEnabled;
	}

	public void setArmorHudEnabled(boolean enabled) {
		this.armorHudEnabled = enabled;
		save();
	}

	/** Remaining-durability percentage at or below which a piece is drawn as a warning. */
	public int armorHudWarnPercent() {
		return armorHudWarnPercent;
	}

	public void setArmorHudWarnPercent(int percent) {
		this.armorHudWarnPercent = Math.clamp(percent, 0, 100);
		save();
	}

	public boolean armorHudOffhandEnabled() {
		return armorHudOffhandEnabled;
	}

	public void setArmorHudOffhandEnabled(boolean enabled) {
		this.armorHudOffhandEnabled = enabled;
		save();
	}

	public boolean armorHudHeldItemEnabled() {
		return armorHudHeldItemEnabled;
	}

	public void setArmorHudHeldItemEnabled(boolean enabled) {
		this.armorHudHeldItemEnabled = enabled;
		save();
	}

	public ArmorDurabilityMode armorHudDurabilityMode() {
		return armorHudDurabilityMode;
	}

	public void setArmorHudDurabilityMode(ArmorDurabilityMode mode) {
		this.armorHudDurabilityMode = mode;
		save();
	}

	public ArmorOrientation armorHudOrientation() {
		return armorHudOrientation;
	}

	public void setArmorHudOrientation(ArmorOrientation orientation) {
		this.armorHudOrientation = orientation;
		save();
	}

	// ------------------------------------------------------------------
	// Client-side environment override (full jar only)
	// ------------------------------------------------------------------

	public TimeOverride timeOverride() {
		return timeOverride;
	}

	public void setTimeOverride(TimeOverride override) {
		this.timeOverride = override;
		save();
	}

	public WeatherOverride weatherOverride() {
		return weatherOverride;
	}

	public void setWeatherOverride(WeatherOverride override) {
		this.weatherOverride = override;
		save();
	}

	// ------------------------------------------------------------------
	// Chunk history / state-triggered macros (full jar only)
	// ------------------------------------------------------------------

	public boolean seedDatabaseEnabled() {
		return seedDatabaseEnabled;
	}

	public void setSeedDatabaseEnabled(boolean enabled) {
		this.seedDatabaseEnabled = enabled;
		save();
	}

	public boolean chunkHistoryEnabled() {
		return chunkHistoryEnabled;
	}

	public void setChunkHistoryEnabled(boolean enabled) {
		this.chunkHistoryEnabled = enabled;
		save();
	}

	public boolean chunkBorderOverlayEnabled() {
		return chunkBorderOverlayEnabled;
	}

	public void setChunkBorderOverlayEnabled(boolean enabled) {
		this.chunkBorderOverlayEnabled = enabled;
		save();
	}

	public boolean lightOverlayEnabled() {
		return lightOverlayEnabled;
	}

	public void setLightOverlayEnabled(boolean enabled) {
		this.lightOverlayEnabled = enabled;
		save();
	}

	public int lightOverlayRadius() {
		return lightOverlayRadius;
	}

	public void setLightOverlayRadius(int radius) {
		this.lightOverlayRadius = Math.clamp(radius, LIGHT_OVERLAY_RADIUS_MIN, LIGHT_OVERLAY_RADIUS_MAX);
		save();
	}

	public int lightOverlayThreshold() {
		return lightOverlayThreshold;
	}

	public void setLightOverlayThreshold(int threshold) {
		this.lightOverlayThreshold = Math.clamp(threshold, LIGHT_OVERLAY_THRESHOLD_MIN, LIGHT_OVERLAY_THRESHOLD_MAX);
		save();
	}

	public boolean lightOverlayShowSafe() {
		return lightOverlayShowSafe;
	}

	public void setLightOverlayShowSafe(boolean show) {
		this.lightOverlayShowSafe = show;
		save();
	}

	public boolean freecamEnabled() {
		return freecamEnabled;
	}

	public void setFreecamEnabled(boolean enabled) {
		this.freecamEnabled = enabled;
		save();
	}

	public int freecamSpeed() {
		return freecamSpeed;
	}

	public void setFreecamSpeed(int speed) {
		this.freecamSpeed = Math.clamp(speed, FREECAM_SPEED_MIN, FREECAM_SPEED_MAX);
		save();
	}

	public boolean aimAssistEnabled() {
		return aimAssistEnabled;
	}

	public void setAimAssistEnabled(boolean enabled) {
		this.aimAssistEnabled = enabled;
		save();
	}

	public int aimAssistStrength() {
		return aimAssistStrength;
	}

	public void setAimAssistStrength(int value) {
		this.aimAssistStrength = Math.clamp(value, 1, 100);
		save();
	}

	public int aimAssistFov() {
		return aimAssistFov;
	}

	public void setAimAssistFov(int value) {
		this.aimAssistFov = Math.clamp(value, 5, 180);
		save();
	}

	public int aimAssistRange() {
		return aimAssistRange;
	}

	public void setAimAssistRange(int value) {
		this.aimAssistRange = Math.clamp(value, 2, 6);
		save();
	}

	public int aimAssistTargets() {
		return aimAssistTargets;
	}

	public void cycleAimAssistTargets() {
		this.aimAssistTargets = (aimAssistTargets + 1) % AIM_TARGET_MODES;
		save();
	}

	public int aimAssistPoint() {
		return aimAssistPoint;
	}

	public void cycleAimAssistPoint() {
		this.aimAssistPoint = (aimAssistPoint + 1) % AIM_POINT_MODES;
		save();
	}

	/** Aim assist stealth preset the slider handle sits on, 0 (raw) to 4 (humanised). */
	public int aimAssistStealth() {
		return aimAssistStealth;
	}

	/**
	 * Applies a preset rung to every individual knob at once. The stage is kept so
	 * the slider handle stays where the user left it; the knobs are what the
	 * module reads.
	 */
	public void applyAimAssistStealthPreset(int stage) {
		int rung = Math.clamp(stage, 0, AIM_ASSIST_STEALTH_STAGES - 1);
		int[] p = AIM_ASSIST_STEALTH_PRESETS[rung];
		this.aimAssistStealth = rung;
		this.aimAssistReactionMin = p[0];
		this.aimAssistReactionMax = p[1];
		this.aimAssistRamp = p[2];
		this.aimAssistNoise = p[3];
		this.aimAssistOvershoot = p[4];
		this.aimAssistSkip = p[5];
		this.aimAssistSpeed = p[6];
		this.aimAssistSnap = p[7] != 0;
		save();
	}

	/** Whether the individual knobs still match the given preset rung. */
	public boolean matchesAimAssistStealthPreset(int stage) {
		if (stage < 0 || stage >= AIM_ASSIST_STEALTH_STAGES) {
			return false;
		}
		int[] p = AIM_ASSIST_STEALTH_PRESETS[stage];
		return aimAssistReactionMin == p[0] && aimAssistReactionMax == p[1] && aimAssistRamp == p[2]
				&& aimAssistNoise == p[3] && aimAssistOvershoot == p[4] && aimAssistSkip == p[5]
				&& aimAssistSpeed == p[6] && aimAssistSnap == (p[7] != 0);
	}

	/**
	 * Whether any humanisation is active. The trigger bot uses this to decide
	 * whether it is worth deferring a swing for a settling aim: at the raw rung
	 * there is nothing to settle.
	 */
	public boolean aimAssistHumanised() {
		return aimAssistReactionMax > 0 || aimAssistRamp < 100 || aimAssistNoise > 0
				|| aimAssistOvershoot > 0 || aimAssistSkip > 0 || aimAssistSpeed < 100 || aimAssistSnap;
	}

	public int aimAssistReactionMin() {
		return aimAssistReactionMin;
	}

	/** Independent of the max on purpose: the module reads the pair as a range and
	 * normalises the order, so dragging one past the other is not an error state
	 * that has to be silently corrected under the user's hand. */
	public void setAimAssistReactionMin(int value) {
		this.aimAssistReactionMin = Math.clamp(value, 0, AIM_ASSIST_REACTION_MAX_TICKS);
		save();
	}

	public int aimAssistReactionMax() {
		return aimAssistReactionMax;
	}

	public void setAimAssistReactionMax(int value) {
		this.aimAssistReactionMax = Math.clamp(value, 0, AIM_ASSIST_REACTION_MAX_TICKS);
		save();
	}

	/** Percent of full gain applied on the first pulling tick; 100 is no ease-in. */
	public int aimAssistRamp() {
		return aimAssistRamp;
	}

	public void setAimAssistRamp(int value) {
		this.aimAssistRamp = Math.clamp(value, 0, 100);
		save();
	}

	/** Per-tick speed jitter width in percent; 0 is a perfectly steady pull. */
	public int aimAssistNoise() {
		return aimAssistNoise;
	}

	public void setAimAssistNoise(int value) {
		this.aimAssistNoise = Math.clamp(value, 0, 100);
		save();
	}

	/** Chance per engagement, in percent, of one deliberate overshoot. */
	public int aimAssistOvershoot() {
		return aimAssistOvershoot;
	}

	public void setAimAssistOvershoot(int value) {
		this.aimAssistOvershoot = Math.clamp(value, 0, 100);
		save();
	}

	/** Chance per tick, in percent, of not correcting at all. */
	public int aimAssistSkip() {
		return aimAssistSkip;
	}

	public void setAimAssistSkip(int value) {
		this.aimAssistSkip = Math.clamp(value, 0, 100);
		save();
	}

	/** Overall pull speed in percent; below 100 settles slower and looks less certain. */
	public int aimAssistSpeed() {
		return aimAssistSpeed;
	}

	public void setAimAssistSpeed(int value) {
		this.aimAssistSpeed = Math.clamp(value, AIM_ASSIST_SPEED_MIN, AIM_ASSIST_SPEED_MAX);
		save();
	}

	/** Whether applied deltas are rounded onto the vanilla mouse grid. */
	public boolean aimAssistSnap() {
		return aimAssistSnap;
	}

	public void setAimAssistSnap(boolean value) {
		this.aimAssistSnap = value;
		save();
	}

	public boolean rangeIndicatorEnabled() {
		return rangeIndicatorEnabled;
	}

	public void setRangeIndicatorEnabled(boolean enabled) {
		this.rangeIndicatorEnabled = enabled;
		save();
	}

	public boolean triggerBotEnabled() {
		return triggerBotEnabled;
	}

	public void setTriggerBotEnabled(boolean enabled) {
		this.triggerBotEnabled = enabled;
		save();
	}

	public int triggerBotTargets() {
		return triggerBotTargets;
	}

	public void cycleTriggerBotTargets() {
		this.triggerBotTargets = (triggerBotTargets + 1) % AIM_TARGET_MODES;
		save();
	}

	/** Percent of the attack cooldown that must have recharged before the trigger bot swings. */
	public int triggerBotCharge() {
		return triggerBotCharge;
	}

	public void setTriggerBotCharge(int value) {
		this.triggerBotCharge = Math.clamp(value, 50, 100);
		save();
	}

	/** Shortest trigger bot reaction delay in milliseconds; never above the max. */
	public int triggerBotDelayMin() {
		return triggerBotDelayMin;
	}

	public void setTriggerBotDelayMin(int value) {
		this.triggerBotDelayMin = Math.clamp(value, TRIGGER_BOT_DELAY_FLOOR, triggerBotDelayMax);
		save();
	}

	/** Longest trigger bot reaction delay in milliseconds; never below the min. */
	public int triggerBotDelayMax() {
		return triggerBotDelayMax;
	}

	public void setTriggerBotDelayMax(int value) {
		this.triggerBotDelayMax = Math.clamp(value, triggerBotDelayMin, TRIGGER_BOT_DELAY_CEILING);
		save();
	}

	public boolean aimAssistOnlyAttacking() {
		return aimAssistOnlyAttacking;
	}

	public void setAimAssistOnlyAttacking(boolean value) {
		this.aimAssistOnlyAttacking = value;
		save();
	}

	public boolean fullbrightEnabled() {
		return fullbrightEnabled;
	}

	public void setFullbrightEnabled(boolean enabled) {
		this.fullbrightEnabled = enabled;
		save();
	}

	public int fullbrightPercent() {
		return fullbrightPercent;
	}

	public void setFullbrightPercent(int percent) {
		this.fullbrightPercent = Math.clamp(percent, FULLBRIGHT_PERCENT_MIN, FULLBRIGHT_PERCENT_MAX);
		save();
	}

	public boolean macroTriggersEnabled() {
		return macroTriggersEnabled;
	}

	public void setMacroTriggersEnabled(boolean enabled) {
		this.macroTriggersEnabled = enabled;
		save();
	}

	// ------------------------------------------------------------------
	// Crystal / Anchor auras (full jar only)
	// ------------------------------------------------------------------

	public boolean crystalAuraEnabled() {
		return crystalAuraEnabled;
	}

	public void setCrystalAuraEnabled(boolean enabled) {
		this.crystalAuraEnabled = enabled;
		save();
	}

	public int crystalAuraRange() {
		return crystalAuraRange;
	}

	public void setCrystalAuraRange(int value) {
		this.crystalAuraRange = Math.clamp(value, AURA_RANGE_MIN, AURA_RANGE_MAX);
		save();
	}

	public int crystalAuraTargets() {
		return crystalAuraTargets;
	}

	public void cycleCrystalAuraTargets() {
		this.crystalAuraTargets = (crystalAuraTargets + 1) % AIM_TARGET_MODES;
		save();
	}

	public int crystalAuraPlaceDelay() {
		return crystalAuraPlaceDelay;
	}

	public void setCrystalAuraPlaceDelay(int value) {
		this.crystalAuraPlaceDelay = Math.clamp(value, AURA_DELAY_MIN, AURA_DELAY_MAX);
		save();
	}

	public int crystalAuraBreakDelay() {
		return crystalAuraBreakDelay;
	}

	public void setCrystalAuraBreakDelay(int value) {
		this.crystalAuraBreakDelay = Math.clamp(value, AURA_DELAY_MIN, AURA_DELAY_MAX);
		save();
	}

	/** Max self-damage in hearts a crystal placement may cause; 0 turns the safety check off. */
	public int crystalAuraMaxSelfDamage() {
		return crystalAuraMaxSelfDamage;
	}

	public void setCrystalAuraMaxSelfDamage(int value) {
		this.crystalAuraMaxSelfDamage = Math.clamp(value, 0, AURA_MAX_SELF_DAMAGE);
		save();
	}

	public boolean anchorAuraEnabled() {
		return anchorAuraEnabled;
	}

	public void setAnchorAuraEnabled(boolean enabled) {
		this.anchorAuraEnabled = enabled;
		save();
	}

	public int anchorAuraRange() {
		return anchorAuraRange;
	}

	public void setAnchorAuraRange(int value) {
		this.anchorAuraRange = Math.clamp(value, AURA_RANGE_MIN, AURA_RANGE_MAX);
		save();
	}

	public int anchorAuraTargets() {
		return anchorAuraTargets;
	}

	public void cycleAnchorAuraTargets() {
		this.anchorAuraTargets = (anchorAuraTargets + 1) % AIM_TARGET_MODES;
		save();
	}

	/** Ticks between the place, charge and trigger steps of an anchor detonation. */
	public int anchorAuraDelay() {
		return anchorAuraDelay;
	}

	public void setAnchorAuraDelay(int value) {
		this.anchorAuraDelay = Math.clamp(value, AURA_DELAY_MIN, AURA_DELAY_MAX);
		save();
	}

	/** Max self-damage in hearts an anchor placement may cause; 0 turns the safety check off. */
	public int anchorAuraMaxSelfDamage() {
		return anchorAuraMaxSelfDamage;
	}

	public void setAnchorAuraMaxSelfDamage(int value) {
		this.anchorAuraMaxSelfDamage = Math.clamp(value, 0, AURA_MAX_SELF_DAMAGE);
		save();
	}

	// ------------------------------------------------------------------
	// Shield breaker (full jar only)
	// ------------------------------------------------------------------

	public boolean shieldBreakerEnabled() {
		return shieldBreakerEnabled;
	}

	public void setShieldBreakerEnabled(boolean enabled) {
		this.shieldBreakerEnabled = enabled;
		save();
	}

	/** Ticks between axe swings at a blocking target. */
	public int shieldBreakerCooldown() {
		return shieldBreakerCooldown;
	}

	public void setShieldBreakerCooldown(int value) {
		this.shieldBreakerCooldown = Math.clamp(value, SHIELD_BREAK_COOLDOWN_MIN, SHIELD_BREAK_COOLDOWN_MAX);
		save();
	}

	private static NexoConfig load() {
		Properties props = new Properties();
		boolean fileExisted = Files.exists(PATH);
		boolean readFailed = false;
		if (fileExisted) {
			try (InputStream in = Files.newInputStream(PATH)) {
				props.load(in);
			} catch (IOException e) {
				LOGGER.warn("Failed to read {}, using defaults", PATH, e);
				readFailed = true;
				// Unknown now: don't bring back a server someone deleted, or write these
				// defaults over their settings to record having done so.
				props.setProperty("defaultServerAdded", "true");
			}
		}
		boolean customMenusEnabled = Boolean.parseBoolean(props.getProperty("customMenusEnabled", "true"));
		boolean customFontEnabled = Boolean.parseBoolean(props.getProperty("customFontEnabled", "true"));
		BackgroundStyle backgroundStyle = enumOrDefault(BackgroundStyle.class, props.getProperty("backgroundStyle"), BackgroundStyle.THEME);
		MatrixColor matrixColor = enumOrDefault(MatrixColor.class, props.getProperty("matrixColor"), MatrixColor.GREEN);
		MatrixDensity matrixDensity = enumOrDefault(MatrixDensity.class, props.getProperty("matrixDensity"), MatrixDensity.NORMAL);
		boolean discordRpcEnabled = Boolean.parseBoolean(props.getProperty("discordRpcEnabled", "true"));
		boolean obscureCoordinatesEnabled = Boolean.parseBoolean(props.getProperty("obscureCoordinatesEnabled", "false"));
		boolean obscureBlockRotationEnabled = Boolean.parseBoolean(props.getProperty("obscureBlockRotationEnabled", "false"));
		boolean obscureBedrockFloorEnabled = Boolean.parseBoolean(props.getProperty("obscureBedrockFloorEnabled", "false"));
		// Configs from before presets existed only have the coordinates flag; CUSTOM keeps its effect.
		ObscurePreset obscurePreset = enumOrDefault(ObscurePreset.class, props.getProperty("obscurePreset"),
				obscureCoordinatesEnabled ? ObscurePreset.CUSTOM : ObscurePreset.NONE);
		return new NexoConfig(customMenusEnabled, customFontEnabled, backgroundStyle, matrixColor, matrixDensity, discordRpcEnabled, obscurePreset, obscureCoordinatesEnabled, obscureBlockRotationEnabled, obscureBedrockFloorEnabled)
				.withBedrockHoleSettings(props)
				.withChatSettings(props)
				.withBadgeSettings(props)
				.withSkinSettings(props)
				.withQolOverlaySettings(props)
				.withArmorHudSettings(props)
				.withFullFeatureSettings(props)
				.withTheme(props)
				.withSetupFlag(props, fileExisted, readFailed);
	}

	private NexoConfig withSetupFlag(Properties props, boolean fileExisted, boolean readFailed) {
		setupDone = NexoSetupLogic.setupDone(fileExisted, readFailed, props.getProperty("setupDone"));
		return this;
	}

	private NexoConfig withTheme(Properties props) {
		theme = enumOrDefault(NexoStyle.Theme.class, props.getProperty("theme"), NexoStyle.Theme.NEXO);
		launcherSyncEnabled = Boolean.parseBoolean(props.getProperty("launcherSyncEnabled", "true"));
		NexoStyle.apply(theme);
		return this;
	}

	/** @see #withBedrockHoleSettings for why these are applied after construction. */
	private NexoConfig withArmorHudSettings(Properties props) {
		armorHudEnabled = Boolean.parseBoolean(props.getProperty("armorHudEnabled", "false"));
		armorHudWarnPercent = boundedIntOrDefault(props.getProperty("armorHudWarnPercent"), 20, 0, 100);
		armorHudOffhandEnabled = Boolean.parseBoolean(props.getProperty("armorHudOffhandEnabled", "true"));
		armorHudHeldItemEnabled = Boolean.parseBoolean(props.getProperty("armorHudHeldItemEnabled", "false"));
		armorHudDurabilityMode = enumOrDefault(ArmorDurabilityMode.class, props.getProperty("armorHudDurabilityMode"), ArmorDurabilityMode.PERCENT);
		armorHudOrientation = enumOrDefault(ArmorOrientation.class, props.getProperty("armorHudOrientation"), ArmorOrientation.VERTICAL);
		armorBarEnabled = Boolean.parseBoolean(props.getProperty("armorBarEnabled", "false"));
		armorBarMaterials = Boolean.parseBoolean(props.getProperty("armorBarMaterials", "true"));
		armorBarEnchants = Boolean.parseBoolean(props.getProperty("armorBarEnchants", "true"));
		armorBarThorns = Boolean.parseBoolean(props.getProperty("armorBarThorns", "true"));
		armorBarDurability = Boolean.parseBoolean(props.getProperty("armorBarDurability", "true"));
		armorBarMending = Boolean.parseBoolean(props.getProperty("armorBarMending", "true"));
		armorBarDamageFeedback = Boolean.parseBoolean(props.getProperty("armorBarDamageFeedback", "true"));
		armorBarDetail = Boolean.parseBoolean(props.getProperty("armorBarDetail", "true"));
		return this;
	}


	/** @see #withBedrockHoleSettings for why these are applied after construction. */
	private NexoConfig withSkinSettings(Properties props) {
		skinOptOut = Set.copyOf(java.util.Arrays.stream(props.getProperty("skinOptOut", "").split(","))
				.map(String::strip).filter(name -> !name.isEmpty()).toList());
		return this;
	}

	/** @see #withBedrockHoleSettings for why these are applied after construction. */
	private NexoConfig withQolOverlaySettings(Properties props) {
		keystrokesHudEnabled = Boolean.parseBoolean(props.getProperty("keystrokesHudEnabled", "false"));
		cpsCounterEnabled = Boolean.parseBoolean(props.getProperty("cpsCounterEnabled", "false"));
		statsHudEnabled = Boolean.parseBoolean(props.getProperty("statsHudEnabled", "false"));
		fpsWindowSeconds = boundedIntOrDefault(props.getProperty("fpsWindowSeconds"), 5, 1, 10);
		potionHudEnabled = Boolean.parseBoolean(props.getProperty("potionHudEnabled", "false"));
		comboCounterEnabled = Boolean.parseBoolean(props.getProperty("comboCounterEnabled", "false"));
		actionbarLogEnabled = Boolean.parseBoolean(props.getProperty("actionbarLogEnabled", "false"));
		pickupLogEnabled = Boolean.parseBoolean(props.getProperty("pickupLogEnabled", "false"));
		inventoryHudEnabled = Boolean.parseBoolean(props.getProperty("inventoryHudEnabled", "false"));
		inventoryHudBackgroundEnabled = Boolean.parseBoolean(props.getProperty("inventoryHudBackgroundEnabled", "true"));
		miniPlayerEnabled = Boolean.parseBoolean(props.getProperty("miniPlayerEnabled", "false"));
		titleNetworkEnabled = Boolean.parseBoolean(props.getProperty("titleNetworkEnabled", "true"));
		windowTitleServerEnabled = Boolean.parseBoolean(props.getProperty("windowTitleServerEnabled", "true"));
		emoteShopEnabled = Boolean.parseBoolean(props.getProperty("emoteShopEnabled", "false"));
		// A new key: 0.9.0 wrote its old default of "off" under the former one, which can't be told from a choice.
		emoteSyncEnabled = Boolean.parseBoolean(props.getProperty("emoteSyncOn", "true"));
		// Replaces the on/off "nexoCapesOn": off becomes "No one". A file from before has only the old key;
		// once saved it has only the new one.
		capeVisibility = enumOrDefault(CapeVisibility.class, props.getProperty("capeVisibility"),
				Boolean.parseBoolean(props.getProperty("nexoCapesOn", "true")) ? CapeVisibility.EVERYONE : CapeVisibility.NO_ONE);
		// Before the three levels it was on or off, and on meant what is now Lively; Calm is the gentler default.
		String physics = props.getProperty("capePhysics");
		capePhysics = physics != null ? Math.floorMod(parseIntOr(physics, 1), CAPE_PHYSICS.length)
				: Boolean.parseBoolean(props.getProperty("wavyCapesOn", "true")) ? 1 : 0;
		emoteSyncNoticeShown = Boolean.parseBoolean(props.getProperty("emoteSyncNoticeShown", "false"));
		whoisChatDefault = Boolean.parseBoolean(props.getProperty("whoisChatDefault", "false"));
		// No key yet (a fresh install, or 0.9.x, whose wheel showed the first owned
		// emotes): start with the starters, so nobody's wheel comes up empty.
		String saved = props.getProperty("emoteWheel");
		String[] wheel = saved != null ? saved.split(",", -1)
				: dev.nexoclient.nexomod.emotes.NexoEmotes.STARTERS.stream().map(emote -> emote.id()).toArray(String[]::new);
		for (int i = 0; i < emoteWheel.length; i++) {
			emoteWheel[i] = i < wheel.length ? wheel[i].trim() : "";
		}
		defaultServerAdded = Boolean.parseBoolean(props.getProperty("defaultServerAdded", "false"));
		hideVanillaActionbar = Boolean.parseBoolean(props.getProperty("hideVanillaActionbar", "false"));
		hideVanillaPotionIcons = Boolean.parseBoolean(props.getProperty("hideVanillaPotionIcons", "false"));
		hideScoreboard = Boolean.parseBoolean(props.getProperty("hideScoreboard", "false"));
		hideBossBars = Boolean.parseBoolean(props.getProperty("hideBossBars", "false"));
		damageNumbersEnabled = Boolean.parseBoolean(props.getProperty("damageNumbersEnabled", "false"));
		smoothEdgesEnabled = Boolean.parseBoolean(props.getProperty("smoothEdgesEnabled", "true"));
		tntTimerEnabled = Boolean.parseBoolean(props.getProperty("tntTimerEnabled", "false"));
		knockbackDisplacementEnabled = Boolean.parseBoolean(props.getProperty("knockbackDisplacementEnabled", "false"));
		durabilityWarningEnabled = Boolean.parseBoolean(props.getProperty("durabilityWarningEnabled", "false"));
		autoReconnectEnabled = Boolean.parseBoolean(props.getProperty("autoReconnectEnabled", "false"));
		stackCountEnabled = Boolean.parseBoolean(props.getProperty("stackCountEnabled", "false"));
		// New key: the old "shulkerPreviewEnabled" saved false for everyone while it was off by default.
		shulkerPreviewEnabled = Boolean.parseBoolean(props.getProperty("shulkerPreviewOn", "true"));
		waypointsEnabled = Boolean.parseBoolean(props.getProperty("waypointsEnabled", "true"));
		replayEnabled = Boolean.parseBoolean(props.getProperty("replayEnabled", "false"));
		containerSearchEnabled = Boolean.parseBoolean(props.getProperty("containerSearchEnabled", "false"));
		oreHighlightEnabled = Boolean.parseBoolean(props.getProperty("oreHighlightEnabled", "false"));
		fallWarningEnabled = Boolean.parseBoolean(props.getProperty("fallWarningEnabled", "false"));
		playerRadarEnabled = Boolean.parseBoolean(props.getProperty("playerRadarEnabled", "false"));
		combatLogEnabled = Boolean.parseBoolean(props.getProperty("combatLogEnabled", "false"));
		serverViewEnabled = Boolean.parseBoolean(props.getProperty("serverViewEnabled", "false"));
		trajectoryEnabled = Boolean.parseBoolean(props.getProperty("trajectoryEnabled", "false"));
		trajectoryTicks = boundedIntOrDefault(props.getProperty("trajectoryTicks"), 100,
				TRAJECTORY_TICKS_MIN, TRAJECTORY_TICKS_MAX);
		targetHudEnabled = Boolean.parseBoolean(props.getProperty("targetHudEnabled", "false"));
		reachDisplayEnabled = Boolean.parseBoolean(props.getProperty("reachDisplayEnabled", "false"));
		totemPopCounterEnabled = Boolean.parseBoolean(props.getProperty("totemPopCounterEnabled", "false"));
		hitOverlayEnabled = Boolean.parseBoolean(props.getProperty("hitOverlayEnabled", "false"));
		hitboxDisplayEnabled = Boolean.parseBoolean(props.getProperty("hitboxDisplayEnabled", "false"));
		critIndicatorEnabled = Boolean.parseBoolean(props.getProperty("critIndicatorEnabled", "false"));
		wTapAssistEnabled = Boolean.parseBoolean(props.getProperty("wTapAssistEnabled", "false"));
		threatWarningEnabled = Boolean.parseBoolean(props.getProperty("threatWarningEnabled", "false"));
		autoTotemEnabled = Boolean.parseBoolean(props.getProperty("autoTotemEnabled", "false"));
		toggleSprintEnabled = Boolean.parseBoolean(props.getProperty("toggleSprintEnabled", "false"));
		toggleSneakEnabled = Boolean.parseBoolean(props.getProperty("toggleSneakEnabled", "false"));
		zoomEnabled = Boolean.parseBoolean(props.getProperty("zoomEnabled", "false"));
		zoomFactor = boundedIntOrDefault(props.getProperty("zoomFactor"), 4, ZOOM_FACTOR_MIN, ZOOM_FACTOR_MAX);
		zoomSmoothEnabled = Boolean.parseBoolean(props.getProperty("zoomSmoothEnabled", "true"));
		screenshotCopyEnabled = Boolean.parseBoolean(props.getProperty("screenshotCopyEnabled", "false"));
		crosshairEnabled = Boolean.parseBoolean(props.getProperty("crosshairEnabled", "false"));
		crosshairShape = enumOrDefault(dev.nexoclient.nexomod.hud.NexoCrosshair.Shape.class, props.getProperty("crosshairShape"), dev.nexoclient.nexomod.hud.NexoCrosshair.Shape.PLUS_GAP);
		crosshairColor = boundedIntOrDefault(props.getProperty("crosshairColor"), 0x00FF66, 0, 0xFFFFFF);
		crosshairSize = boundedIntOrDefault(props.getProperty("crosshairSize"), 5, 1, 20);
		crosshairThickness = boundedIntOrDefault(props.getProperty("crosshairThickness"), 1, 1, 6);
		crosshairGap = boundedIntOrDefault(props.getProperty("crosshairGap"), 2, 0, 12);
		crosshairOutline = Boolean.parseBoolean(props.getProperty("crosshairOutline", "true"));
		crosshairCooldown = Boolean.parseBoolean(props.getProperty("crosshairCooldown", "true"));
		return this;
	}

	/** @see #withBedrockHoleSettings for why these are applied after construction. */
	private NexoConfig withChatSettings(Properties props) {
		chatHistoryEnabled = Boolean.parseBoolean(props.getProperty("chatHistoryEnabled", "false"));
		chatFilterEnabled = Boolean.parseBoolean(props.getProperty("chatFilterEnabled", "true"));
		return this;
	}

	private NexoConfig withBadgeSettings(Properties props) {
		badgeSyncEnabled = Boolean.parseBoolean(props.getProperty("badgeSyncEnabled", "true"));
		// The pre-0.6.1 `badgeSyncRegistered` boolean is deliberately not read.
		// It said "somebody here is registered" without saying who, so there is
		// nothing to migrate it to. Dropping it re-registers on the next start,
		// which is idempotent on the service side and costs one request.
		for (String part : props.getProperty("badgeSyncRegisteredAccounts", "").split(",")) {
			String trimmed = part.trim();
			if (trimmed.isEmpty()) {
				continue;
			}
			// `uuid=epoch` since 0.6.2. A bare `uuid` is what 0.6.1 wrote; it
			// reads as "registered, but at an unknown time", which the daily
			// check treats as due and re-registers on the next launch.
			int split = trimmed.indexOf('=');
			String id = split < 0 ? trimmed : trimmed.substring(0, split);
			long at = 0L;
			if (split >= 0) {
				try {
					at = Long.parseLong(trimmed.substring(split + 1).trim());
				} catch (NumberFormatException e) {
					at = 0L;
				}
			}
			try {
				badgeSyncRegisteredAccounts.put(UUID.fromString(id.trim()), at);
			} catch (IllegalArgumentException e) {
				LOGGER.warn("Ignoring malformed badge account id {}", trimmed);
			}
		}
		return this;
	}

	/**
	 * Settings only the full jar's screens can edit. Loaded unconditionally: the
	 * light jar has no way to change them, but it must still round-trip them
	 * rather than delete them, or running the light jar once would silently wipe
	 * the full jar's configuration.
	 */
	private NexoConfig withFullFeatureSettings(Properties props) {
		tacticalEnabled = Boolean.parseBoolean(props.getProperty("tacticalEnabled", "false"));
		tacticalRange = boundedIntOrDefault(props.getProperty("tacticalRange"), 48, MIN_TACTICAL_RANGE, MAX_TACTICAL_RANGE);
		tacticalCategoryMask = boundedIntOrDefault(props.getProperty("tacticalCategoryMask"),
				DEFAULT_TACTICAL_CATEGORIES, 0, Integer.MAX_VALUE);
		tacticalLabelsEnabled = Boolean.parseBoolean(props.getProperty("tacticalLabelsEnabled", "true"));
		timeOverride = enumOrDefault(TimeOverride.class, props.getProperty("timeOverride"), TimeOverride.OFF);
		weatherOverride = enumOrDefault(WeatherOverride.class, props.getProperty("weatherOverride"), WeatherOverride.OFF);
		chunkHistoryEnabled = Boolean.parseBoolean(props.getProperty("chunkHistoryEnabled", "false"));
		seedDatabaseEnabled = Boolean.parseBoolean(props.getProperty("seedDatabaseEnabled", "true"));
		chunkBorderOverlayEnabled = Boolean.parseBoolean(props.getProperty("chunkBorderOverlayEnabled", "false"));
		lightOverlayEnabled = Boolean.parseBoolean(props.getProperty("lightOverlayEnabled", "false"));
		lightOverlayRadius = boundedIntOrDefault(props.getProperty("lightOverlayRadius"), 16,
				LIGHT_OVERLAY_RADIUS_MIN, LIGHT_OVERLAY_RADIUS_MAX);
		lightOverlayThreshold = boundedIntOrDefault(props.getProperty("lightOverlayThreshold"), 0,
				LIGHT_OVERLAY_THRESHOLD_MIN, LIGHT_OVERLAY_THRESHOLD_MAX);
		lightOverlayShowSafe = Boolean.parseBoolean(props.getProperty("lightOverlayShowSafe", "false"));
		freecamEnabled = Boolean.parseBoolean(props.getProperty("freecamEnabled", "false"));
		aimAssistEnabled = Boolean.parseBoolean(props.getProperty("aimAssistEnabled", "false"));
		aimAssistStrength = boundedIntOrDefault(props.getProperty("aimAssistStrength"), 30, 1, 100);
		aimAssistFov = boundedIntOrDefault(props.getProperty("aimAssistFov"), 60, 5, 180);
		aimAssistRange = boundedIntOrDefault(props.getProperty("aimAssistRange"), 4, 2, 6);
		aimAssistTargets = boundedIntOrDefault(props.getProperty("aimAssistTargets"), 0, 0, AIM_TARGET_MODES - 1);
		aimAssistPoint = boundedIntOrDefault(props.getProperty("aimAssistPoint"), 0, 0, AIM_POINT_MODES - 1);
		aimAssistStealth = boundedIntOrDefault(props.getProperty("aimAssistStealth"),
				AIM_ASSIST_STEALTH_DEFAULT, 0, AIM_ASSIST_STEALTH_STAGES - 1);
		aimAssistReactionMin = boundedIntOrDefault(props.getProperty("aimAssistReactionMin"),
				1, 0, AIM_ASSIST_REACTION_MAX_TICKS);
		aimAssistReactionMax = boundedIntOrDefault(props.getProperty("aimAssistReactionMax"),
				2, 0, AIM_ASSIST_REACTION_MAX_TICKS);
		if (aimAssistReactionMin > aimAssistReactionMax) {
			int lower = aimAssistReactionMax;
			aimAssistReactionMax = aimAssistReactionMin;
			aimAssistReactionMin = lower;
		}
		aimAssistRamp = boundedIntOrDefault(props.getProperty("aimAssistRamp"), 65, 0, 100);
		aimAssistNoise = boundedIntOrDefault(props.getProperty("aimAssistNoise"), 25, 0, 100);
		aimAssistOvershoot = boundedIntOrDefault(props.getProperty("aimAssistOvershoot"), 5, 0, 100);
		aimAssistSkip = boundedIntOrDefault(props.getProperty("aimAssistSkip"), 1, 0, 100);
		aimAssistSpeed = boundedIntOrDefault(props.getProperty("aimAssistSpeed"), 95,
				AIM_ASSIST_SPEED_MIN, AIM_ASSIST_SPEED_MAX);
		aimAssistSnap = Boolean.parseBoolean(props.getProperty("aimAssistSnap", "true"));
		rangeIndicatorEnabled = Boolean.parseBoolean(props.getProperty("rangeIndicatorEnabled", "false"));
		triggerBotEnabled = Boolean.parseBoolean(props.getProperty("triggerBotEnabled", "false"));
		triggerBotTargets = boundedIntOrDefault(props.getProperty("triggerBotTargets"), 0, 0, AIM_TARGET_MODES - 1);
		triggerBotCharge = boundedIntOrDefault(props.getProperty("triggerBotCharge"), 90, 50, 100);
		triggerBotDelayMin = boundedIntOrDefault(props.getProperty("triggerBotDelayMin"),
				TRIGGER_BOT_DELAY_MIN_DEFAULT, TRIGGER_BOT_DELAY_FLOOR, TRIGGER_BOT_DELAY_CEILING);
		triggerBotDelayMax = boundedIntOrDefault(props.getProperty("triggerBotDelayMax"),
				TRIGGER_BOT_DELAY_MAX_DEFAULT, TRIGGER_BOT_DELAY_FLOOR, TRIGGER_BOT_DELAY_CEILING);
		// A hand-edited file can invert the window; heal it rather than silently
		// pinning both ends to whichever one came first.
		if (triggerBotDelayMin > triggerBotDelayMax) {
			int lower = triggerBotDelayMax;
			triggerBotDelayMax = triggerBotDelayMin;
			triggerBotDelayMin = lower;
		}
		aimAssistOnlyAttacking = Boolean.parseBoolean(props.getProperty("aimAssistOnlyAttacking", "true"));
		freecamSpeed = boundedIntOrDefault(props.getProperty("freecamSpeed"), 2,
				FREECAM_SPEED_MIN, FREECAM_SPEED_MAX);
		fullbrightEnabled = Boolean.parseBoolean(props.getProperty("fullbrightEnabled", "false"));
		fullbrightPercent = boundedIntOrDefault(props.getProperty("fullbrightPercent"), 100,
				FULLBRIGHT_PERCENT_MIN, FULLBRIGHT_PERCENT_MAX);
		macroTriggersEnabled = Boolean.parseBoolean(props.getProperty("macroTriggersEnabled", "false"));
		crystalAuraEnabled = Boolean.parseBoolean(props.getProperty("crystalAuraEnabled", "false"));
		crystalAuraRange = boundedIntOrDefault(props.getProperty("crystalAuraRange"), 4, AURA_RANGE_MIN, AURA_RANGE_MAX);
		crystalAuraTargets = boundedIntOrDefault(props.getProperty("crystalAuraTargets"), 0, 0, AIM_TARGET_MODES - 1);
		crystalAuraPlaceDelay = boundedIntOrDefault(props.getProperty("crystalAuraPlaceDelay"), 1, AURA_DELAY_MIN, AURA_DELAY_MAX);
		crystalAuraBreakDelay = boundedIntOrDefault(props.getProperty("crystalAuraBreakDelay"), 1, AURA_DELAY_MIN, AURA_DELAY_MAX);
		crystalAuraMaxSelfDamage = boundedIntOrDefault(props.getProperty("crystalAuraMaxSelfDamage"), 4, 0, AURA_MAX_SELF_DAMAGE);
		anchorAuraEnabled = Boolean.parseBoolean(props.getProperty("anchorAuraEnabled", "false"));
		anchorAuraRange = boundedIntOrDefault(props.getProperty("anchorAuraRange"), 4, AURA_RANGE_MIN, AURA_RANGE_MAX);
		anchorAuraTargets = boundedIntOrDefault(props.getProperty("anchorAuraTargets"), 0, 0, AIM_TARGET_MODES - 1);
		anchorAuraDelay = boundedIntOrDefault(props.getProperty("anchorAuraDelay"), 1, AURA_DELAY_MIN, AURA_DELAY_MAX);
		anchorAuraMaxSelfDamage = boundedIntOrDefault(props.getProperty("anchorAuraMaxSelfDamage"), 4, 0, AURA_MAX_SELF_DAMAGE);
		shieldBreakerEnabled = Boolean.parseBoolean(props.getProperty("shieldBreakerEnabled", "false"));
		shieldBreakerCooldown = boundedIntOrDefault(props.getProperty("shieldBreakerCooldown"), 4,
				SHIELD_BREAK_COOLDOWN_MIN, SHIELD_BREAK_COOLDOWN_MAX);
		return this;
	}

	/**
	 * Applied after construction rather than through the constructor, which
	 * already carries as many positional booleans as is readable — one more
	 * block of them would be a swap waiting to happen.
	 */
	private NexoConfig withBedrockHoleSettings(Properties props) {
		bedrockHoleFinderEnabled = Boolean.parseBoolean(props.getProperty("bedrockHoleFinderEnabled", "false"));
		bedrockHoleRadius = enumOrDefault(BedrockHoleRadius.class, props.getProperty("bedrockHoleRadius"), BedrockHoleRadius.CHUNKS_8);
		bedrockHoleMinSize = intOrDefault(props.getProperty("bedrockHoleMinSize"), 2);
		bedrockHoleMaxSize = Math.max(bedrockHoleMinSize, intOrDefault(props.getProperty("bedrockHoleMaxSize"), 30));
		bedrockHoleShowCoordsEnabled = Boolean.parseBoolean(props.getProperty("bedrockHoleShowCoordsEnabled", "true"));
		bedrockHoleLabelsEnabled = Boolean.parseBoolean(props.getProperty("bedrockHoleLabelsEnabled", "true"));
		bedrockHoleChatEnabled = Boolean.parseBoolean(props.getProperty("bedrockHoleChatEnabled", "true"));
		bedrockHoleToastEnabled = Boolean.parseBoolean(props.getProperty("bedrockHoleToastEnabled", "false"));
		bedrockHoleSoundEnabled = Boolean.parseBoolean(props.getProperty("bedrockHoleSoundEnabled", "true"));
		return this;
	}

	/**
	 * Like {@link #intOrDefault}, but with the bounds passed in.
	 * {@code intOrDefault} clamps to the bedrock-hole size range specifically,
	 * which is wrong for every setting that isn't one — reusing it for the
	 * tactical range would silently cap it at 64 blocks.
	 */
	private static int boundedIntOrDefault(String value, int fallback, int min, int max) {
		if (value == null) {
			return fallback;
		}
		try {
			return Math.clamp(Integer.parseInt(value.trim()), min, max);
		} catch (NumberFormatException e) {
			return fallback;
		}
	}

	private static int intOrDefault(String value, int fallback) {
		if (value == null) {
			return fallback;
		}
		try {
			return Math.clamp(Integer.parseInt(value.trim()), MIN_HOLE_SIZE_FLOOR, MAX_HOLE_SIZE_CEILING);
		} catch (NumberFormatException e) {
			return fallback;
		}
	}

	private static <E extends Enum<E>> E enumOrDefault(Class<E> type, String value, E fallback) {
		if (value == null) {
			return fallback;
		}
		try {
			return Enum.valueOf(type, value);
		} catch (IllegalArgumentException e) {
			return fallback;
		}
	}

	private void save() {
		Properties props = new Properties();
		props.setProperty("customMenusEnabled", Boolean.toString(customMenusEnabled));
		props.setProperty("skinOptOut", String.join(",", new java.util.TreeSet<>(skinOptOut)));
		props.setProperty("customFontEnabled", Boolean.toString(customFontEnabled));
		props.setProperty("smoothEdgesEnabled", Boolean.toString(smoothEdgesEnabled));
		props.setProperty("backgroundStyle", backgroundStyle.name());
		props.setProperty("theme", theme.name());
		props.setProperty("launcherSyncEnabled", Boolean.toString(launcherSyncEnabled));
		props.setProperty("matrixColor", matrixColor.name());
		props.setProperty("matrixDensity", matrixDensity.name());
		props.setProperty("discordRpcEnabled", Boolean.toString(discordRpcEnabled));
		props.setProperty("obscurePreset", obscurePreset.name());
		props.setProperty("obscureCoordinatesEnabled", Boolean.toString(obscureCoordinatesEnabled));
		props.setProperty("obscureBlockRotationEnabled", Boolean.toString(obscureBlockRotationEnabled));
		props.setProperty("obscureBedrockFloorEnabled", Boolean.toString(obscureBedrockFloorEnabled));
		props.setProperty("bedrockHoleFinderEnabled", Boolean.toString(bedrockHoleFinderEnabled));
		props.setProperty("bedrockHoleRadius", bedrockHoleRadius.name());
		props.setProperty("bedrockHoleMinSize", Integer.toString(bedrockHoleMinSize));
		props.setProperty("bedrockHoleMaxSize", Integer.toString(bedrockHoleMaxSize));
		props.setProperty("bedrockHoleShowCoordsEnabled", Boolean.toString(bedrockHoleShowCoordsEnabled));
		props.setProperty("bedrockHoleLabelsEnabled", Boolean.toString(bedrockHoleLabelsEnabled));
		props.setProperty("bedrockHoleChatEnabled", Boolean.toString(bedrockHoleChatEnabled));
		props.setProperty("bedrockHoleToastEnabled", Boolean.toString(bedrockHoleToastEnabled));
		props.setProperty("bedrockHoleSoundEnabled", Boolean.toString(bedrockHoleSoundEnabled));
		props.setProperty("chatHistoryEnabled", Boolean.toString(chatHistoryEnabled));
		props.setProperty("chatFilterEnabled", Boolean.toString(chatFilterEnabled));
		props.setProperty("badgeSyncEnabled", Boolean.toString(badgeSyncEnabled));
		props.setProperty("badgeSyncRegisteredAccounts", badgeSyncRegisteredAccounts.entrySet()
				.stream()
				.map(entry -> entry.getKey() + "=" + entry.getValue())
				.sorted()
				.collect(Collectors.joining(",")));
		props.setProperty("keystrokesHudEnabled", Boolean.toString(keystrokesHudEnabled));
		props.setProperty("cpsCounterEnabled", Boolean.toString(cpsCounterEnabled));
		props.setProperty("statsHudEnabled", Boolean.toString(statsHudEnabled));
		props.setProperty("fpsWindowSeconds", Integer.toString(fpsWindowSeconds));
		props.setProperty("potionHudEnabled", Boolean.toString(potionHudEnabled));
		props.setProperty("comboCounterEnabled", Boolean.toString(comboCounterEnabled));
		props.setProperty("actionbarLogEnabled", Boolean.toString(actionbarLogEnabled));
		props.setProperty("pickupLogEnabled", Boolean.toString(pickupLogEnabled));
		props.setProperty("inventoryHudEnabled", Boolean.toString(inventoryHudEnabled));
		props.setProperty("inventoryHudBackgroundEnabled", Boolean.toString(inventoryHudBackgroundEnabled));
		props.setProperty("miniPlayerEnabled", Boolean.toString(miniPlayerEnabled));
		props.setProperty("titleNetworkEnabled", Boolean.toString(titleNetworkEnabled));
		props.setProperty("windowTitleServerEnabled", Boolean.toString(windowTitleServerEnabled));
		props.setProperty("emoteShopEnabled", Boolean.toString(emoteShopEnabled));
		props.setProperty("emoteSyncOn", Boolean.toString(emoteSyncEnabled));
		props.setProperty("capeVisibility", capeVisibility.name());
		props.setProperty("capePhysics", Integer.toString(capePhysics));
		props.setProperty("emoteSyncNoticeShown", Boolean.toString(emoteSyncNoticeShown));
		props.setProperty("whoisChatDefault", Boolean.toString(whoisChatDefault));
		props.setProperty("emoteWheel", String.join(",", emoteWheel));
		props.setProperty("defaultServerAdded", Boolean.toString(defaultServerAdded));
		props.setProperty("setupDone", Boolean.toString(setupDone));
		props.setProperty("hideVanillaActionbar", Boolean.toString(hideVanillaActionbar));
		props.setProperty("hideVanillaPotionIcons", Boolean.toString(hideVanillaPotionIcons));
		props.setProperty("hideScoreboard", Boolean.toString(hideScoreboard));
		props.setProperty("hideBossBars", Boolean.toString(hideBossBars));
		props.setProperty("damageNumbersEnabled", Boolean.toString(damageNumbersEnabled));
		props.setProperty("tntTimerEnabled", Boolean.toString(tntTimerEnabled));
		props.setProperty("knockbackDisplacementEnabled", Boolean.toString(knockbackDisplacementEnabled));
		props.setProperty("durabilityWarningEnabled", Boolean.toString(durabilityWarningEnabled));
		props.setProperty("autoReconnectEnabled", Boolean.toString(autoReconnectEnabled));
		props.setProperty("stackCountEnabled", Boolean.toString(stackCountEnabled));
		props.setProperty("shulkerPreviewOn", Boolean.toString(shulkerPreviewEnabled));
		props.setProperty("waypointsEnabled", Boolean.toString(waypointsEnabled));
		props.setProperty("replayEnabled", Boolean.toString(replayEnabled));
		props.setProperty("containerSearchEnabled", Boolean.toString(containerSearchEnabled));
		props.setProperty("oreHighlightEnabled", Boolean.toString(oreHighlightEnabled));
		props.setProperty("fallWarningEnabled", Boolean.toString(fallWarningEnabled));
		props.setProperty("playerRadarEnabled", Boolean.toString(playerRadarEnabled));
		props.setProperty("combatLogEnabled", Boolean.toString(combatLogEnabled));
		props.setProperty("serverViewEnabled", Boolean.toString(serverViewEnabled));
		props.setProperty("trajectoryEnabled", Boolean.toString(trajectoryEnabled));
		props.setProperty("trajectoryTicks", Integer.toString(trajectoryTicks));
		props.setProperty("targetHudEnabled", Boolean.toString(targetHudEnabled));
		props.setProperty("reachDisplayEnabled", Boolean.toString(reachDisplayEnabled));
		props.setProperty("totemPopCounterEnabled", Boolean.toString(totemPopCounterEnabled));
		props.setProperty("hitOverlayEnabled", Boolean.toString(hitOverlayEnabled));
		props.setProperty("hitboxDisplayEnabled", Boolean.toString(hitboxDisplayEnabled));
		props.setProperty("critIndicatorEnabled", Boolean.toString(critIndicatorEnabled));
		props.setProperty("wTapAssistEnabled", Boolean.toString(wTapAssistEnabled));
		props.setProperty("threatWarningEnabled", Boolean.toString(threatWarningEnabled));
		props.setProperty("autoTotemEnabled", Boolean.toString(autoTotemEnabled));
		props.setProperty("toggleSprintEnabled", Boolean.toString(toggleSprintEnabled));
		props.setProperty("toggleSneakEnabled", Boolean.toString(toggleSneakEnabled));
		props.setProperty("zoomEnabled", Boolean.toString(zoomEnabled));
		props.setProperty("zoomFactor", Integer.toString(zoomFactor));
		props.setProperty("zoomSmoothEnabled", Boolean.toString(zoomSmoothEnabled));
		props.setProperty("screenshotCopyEnabled", Boolean.toString(screenshotCopyEnabled));
		props.setProperty("crosshairEnabled", Boolean.toString(crosshairEnabled));
		props.setProperty("crosshairShape", crosshairShape.name());
		props.setProperty("crosshairColor", Integer.toString(crosshairColor));
		props.setProperty("crosshairSize", Integer.toString(crosshairSize));
		props.setProperty("crosshairThickness", Integer.toString(crosshairThickness));
		props.setProperty("crosshairGap", Integer.toString(crosshairGap));
		props.setProperty("crosshairOutline", Boolean.toString(crosshairOutline));
		props.setProperty("crosshairCooldown", Boolean.toString(crosshairCooldown));
		props.setProperty("tacticalEnabled", Boolean.toString(tacticalEnabled));
		props.setProperty("tacticalRange", Integer.toString(tacticalRange));
		props.setProperty("tacticalCategoryMask", Integer.toString(tacticalCategoryMask));
		props.setProperty("tacticalLabelsEnabled", Boolean.toString(tacticalLabelsEnabled));
		props.setProperty("armorHudEnabled", Boolean.toString(armorHudEnabled));
		props.setProperty("armorHudWarnPercent", Integer.toString(armorHudWarnPercent));
		props.setProperty("armorHudOffhandEnabled", Boolean.toString(armorHudOffhandEnabled));
		props.setProperty("armorHudHeldItemEnabled", Boolean.toString(armorHudHeldItemEnabled));
		props.setProperty("armorHudDurabilityMode", armorHudDurabilityMode.name());
		props.setProperty("armorHudOrientation", armorHudOrientation.name());
		props.setProperty("armorBarEnabled", Boolean.toString(armorBarEnabled));
		props.setProperty("armorBarMaterials", Boolean.toString(armorBarMaterials));
		props.setProperty("armorBarEnchants", Boolean.toString(armorBarEnchants));
		props.setProperty("armorBarThorns", Boolean.toString(armorBarThorns));
		props.setProperty("armorBarDurability", Boolean.toString(armorBarDurability));
		props.setProperty("armorBarMending", Boolean.toString(armorBarMending));
		props.setProperty("armorBarDamageFeedback", Boolean.toString(armorBarDamageFeedback));
		props.setProperty("armorBarDetail", Boolean.toString(armorBarDetail));
		props.setProperty("timeOverride", timeOverride.name());
		props.setProperty("weatherOverride", weatherOverride.name());
		props.setProperty("chunkHistoryEnabled", Boolean.toString(chunkHistoryEnabled));
		props.setProperty("seedDatabaseEnabled", Boolean.toString(seedDatabaseEnabled));
		props.setProperty("chunkBorderOverlayEnabled", Boolean.toString(chunkBorderOverlayEnabled));
		props.setProperty("lightOverlayEnabled", Boolean.toString(lightOverlayEnabled));
		props.setProperty("lightOverlayRadius", Integer.toString(lightOverlayRadius));
		props.setProperty("lightOverlayThreshold", Integer.toString(lightOverlayThreshold));
		props.setProperty("lightOverlayShowSafe", Boolean.toString(lightOverlayShowSafe));
		props.setProperty("freecamEnabled", Boolean.toString(freecamEnabled));
		props.setProperty("freecamSpeed", Integer.toString(freecamSpeed));
		props.setProperty("aimAssistEnabled", Boolean.toString(aimAssistEnabled));
		props.setProperty("aimAssistStrength", Integer.toString(aimAssistStrength));
		props.setProperty("aimAssistFov", Integer.toString(aimAssistFov));
		props.setProperty("aimAssistRange", Integer.toString(aimAssistRange));
		props.setProperty("aimAssistTargets", Integer.toString(aimAssistTargets));
		props.setProperty("aimAssistPoint", Integer.toString(aimAssistPoint));
		props.setProperty("aimAssistStealth", Integer.toString(aimAssistStealth));
		props.setProperty("aimAssistReactionMin", Integer.toString(aimAssistReactionMin));
		props.setProperty("aimAssistReactionMax", Integer.toString(aimAssistReactionMax));
		props.setProperty("aimAssistRamp", Integer.toString(aimAssistRamp));
		props.setProperty("aimAssistNoise", Integer.toString(aimAssistNoise));
		props.setProperty("aimAssistOvershoot", Integer.toString(aimAssistOvershoot));
		props.setProperty("aimAssistSkip", Integer.toString(aimAssistSkip));
		props.setProperty("aimAssistSpeed", Integer.toString(aimAssistSpeed));
		props.setProperty("aimAssistSnap", Boolean.toString(aimAssistSnap));
		props.setProperty("rangeIndicatorEnabled", Boolean.toString(rangeIndicatorEnabled));
		props.setProperty("triggerBotEnabled", Boolean.toString(triggerBotEnabled));
		props.setProperty("triggerBotTargets", Integer.toString(triggerBotTargets));
		props.setProperty("triggerBotCharge", Integer.toString(triggerBotCharge));
		props.setProperty("triggerBotDelayMin", Integer.toString(triggerBotDelayMin));
		props.setProperty("triggerBotDelayMax", Integer.toString(triggerBotDelayMax));
		props.setProperty("aimAssistOnlyAttacking", Boolean.toString(aimAssistOnlyAttacking));
		props.setProperty("fullbrightEnabled", Boolean.toString(fullbrightEnabled));
		props.setProperty("fullbrightPercent", Integer.toString(fullbrightPercent));
		props.setProperty("macroTriggersEnabled", Boolean.toString(macroTriggersEnabled));
		props.setProperty("crystalAuraEnabled", Boolean.toString(crystalAuraEnabled));
		props.setProperty("crystalAuraRange", Integer.toString(crystalAuraRange));
		props.setProperty("crystalAuraTargets", Integer.toString(crystalAuraTargets));
		props.setProperty("crystalAuraPlaceDelay", Integer.toString(crystalAuraPlaceDelay));
		props.setProperty("crystalAuraBreakDelay", Integer.toString(crystalAuraBreakDelay));
		props.setProperty("crystalAuraMaxSelfDamage", Integer.toString(crystalAuraMaxSelfDamage));
		props.setProperty("anchorAuraEnabled", Boolean.toString(anchorAuraEnabled));
		props.setProperty("anchorAuraRange", Integer.toString(anchorAuraRange));
		props.setProperty("anchorAuraTargets", Integer.toString(anchorAuraTargets));
		props.setProperty("anchorAuraDelay", Integer.toString(anchorAuraDelay));
		props.setProperty("anchorAuraMaxSelfDamage", Integer.toString(anchorAuraMaxSelfDamage));
		props.setProperty("shieldBreakerEnabled", Boolean.toString(shieldBreakerEnabled));
		props.setProperty("shieldBreakerCooldown", Integer.toString(shieldBreakerCooldown));
		try {
			Files.createDirectories(PATH.getParent());
			// By way of a temporary file, so a crash mid-write can't lose every setting.
			Path temporary = PATH.resolveSibling(PATH.getFileName() + ".tmp");
			try (OutputStream out = Files.newOutputStream(temporary)) {
				props.store(out, "Nexo Client appearance settings");
			}
			Files.move(temporary, PATH, java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException e) {
			LOGGER.warn("Failed to save {}", PATH, e);
		}
	}

	private static int parseIntOr(String text, int fallback) {
		try {
			return Integer.parseInt(text.strip());
		} catch (NumberFormatException e) {
			return fallback;
		}
	}
}
