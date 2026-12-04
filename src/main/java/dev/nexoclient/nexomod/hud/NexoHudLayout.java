package dev.nexoclient.nexomod.hud;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import net.fabricmc.loader.api.FabricLoader;

/**
 * Custom position/scale for HUD elements dragged in {@code NexoHudEditorScreen}.
 *
 * <p>Deliberately sparse: an element with no entry here just keeps computing
 * its own built-in default position (centered under the crosshair, hugging
 * the hotbar, on the right edge — whatever that element's own layout formula
 * already does). Dragging one in the editor is what creates an entry, and
 * only for that one element — this is an override map, not a replacement for
 * every element's sensible default.
 *
 * <p>Position is stored as absolute pixels on the resolution it was set at,
 * not anchored to a corner. ponytail: a corner-relative offset would survive
 * a big resolution change more gracefully (an element dragged near an edge
 * would stay near that edge); absolute pixels can drift or clip off-screen
 * after a large resolution jump. Rendering clamps the box back on-screen as
 * a cheap safety net (see each element's {@code resolveBounds}), but a real
 * fix is corner-anchored storage — worth doing if this ever bites, not
 * before.
 */
public final class NexoHudLayout {
	private static final Logger LOGGER = LoggerFactory.getLogger("nexomod/hudlayout");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	/**
	 * Keyed by name, not by {@link Element}: the Tactical jar's HUD pieces are
	 * registered as {@link NexoHudSlots} under string keys, and an enum here would
	 * have to name them in the Legit jar. The file is unchanged: Gson wrote enum
	 * keys as their names, which is exactly what these keys are.
	 */
	private static final Type MAP_TYPE = new TypeToken<Map<String, Position>>() {
	}.getType();
	private static final Path PATH = FabricLoader.getInstance().getConfigDir().resolve("nexomod-hud-layout.json");

	/** Every HUD element the editor can drag. Adding one here is the only step needed to make it editable. */
	public enum Element {
		KEYSTROKES, CPS, ARMOR, STATS, POTION, COMBO, ACTIONBAR_LOG, PICKUP_LOG, SECOND_CHAT, INVENTORY, MINI_PLAYER,
		TARGET, TOGGLE_KEYS,
		/**
		 * Vanilla's own HUD pieces, moved by translating the pose vanilla draws
		 * under rather than by any position of ours — see {@link NexoVanillaHud}.
		 * Their stored position is still an absolute screen position like every
		 * other entry here; the offset is derived from it at draw time.
		 */
		VANILLA_ACTIONBAR, VANILLA_POTIONS, VANILLA_SCOREBOARD, VANILLA_BOSS_BAR,
		VANILLA_HOTBAR, VANILLA_HEALTH, VANILLA_FOOD, VANILLA_AIR, VANILLA_ARMOR, VANILLA_XP_BAR, VANILLA_XP_LEVEL,
		VANILLA_HELD_ITEM, VANILLA_TITLE, VANILLA_SUBTITLES, VANILLA_PLAYER_LIST
	}

	/** Top-left pixel position plus a size multiplier, applied to the element's own nominal size. */
	public static final class Position {
		public int x;
		public int y;
		public float scale = 1.0f;

		public Position() {
		}

		public Position(int x, int y, float scale) {
			this.x = x;
			this.y = y;
			this.scale = scale;
		}
	}

	private static NexoHudLayout instance;

	private final Map<String, Position> overrides;

	private NexoHudLayout(Map<String, Position> overrides) {
		this.overrides = overrides;
	}

	public static synchronized NexoHudLayout get() {
		if (instance == null) {
			instance = load();
		}
		return instance;
	}

	/** The stored override for `element`, or null if it still uses its own default layout. */
	public Position get(Element element) {
		return overrides.get(element.name());
	}

	/** Same, for a {@link NexoHudSlots} key. */
	public Position get(String key) {
		return overrides.get(key);
	}

	/**
	 * Updates the live in-memory position only — deliberately does not write
	 * to disk. {@code NexoHudEditorScreen} calls this once per frame
	 * of a drag, dozens of times over the course of one drag; a
	 * disk write on every one of those would be needless I/O and could stutter
	 * the drag. Call {@link #save()} once the gesture ends.
	 */
	public void set(Element element, Position position) {
		overrides.put(element.name(), position);
	}

	public void set(String key, Position position) {
		overrides.put(key, position);
	}

	public void reset(Element element) {
		if (overrides.remove(element.name()) != null) {
			save();
		}
	}

	public void resetAll() {
		// Only what this build can edit: the file also holds the other edition's
		// keys, and "reset" in one jar must not erase the other jar's layout.
		boolean changed = overrides.keySet().removeIf(NexoHudLayout::knownHere);
		if (changed) {
			save();
		}
	}

	private static boolean knownHere(String key) {
		for (Element element : Element.values()) {
			if (element.name().equals(key)) {
				return true;
			}
		}
		for (NexoHudSlots.Slot slot : NexoHudSlots.all()) {
			if (slot.key().equals(key)) {
				return true;
			}
		}
		return false;
	}

	/** Persists whatever {@link #set} has changed since the last save. */
	public void save() {
		try {
			Files.createDirectories(PATH.getParent());
			// Beside the file and moved over it: a crash mid-write can't truncate the whole layout.
			Path temp = PATH.resolveSibling(PATH.getFileName() + ".tmp");
			try (Writer writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
				GSON.toJson(overrides, MAP_TYPE, writer);
			}
			Files.move(temp, PATH, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException e) {
			LOGGER.warn("Failed to save {}", PATH, e);
		}
	}

	private static NexoHudLayout load() {
		if (!Files.exists(PATH)) {
			return new NexoHudLayout(new HashMap<>());
		}
		try (Reader reader = Files.newBufferedReader(PATH, StandardCharsets.UTF_8)) {
			Map<String, Position> loaded = GSON.fromJson(reader, MAP_TYPE);
			Map<String, Position> clean = new HashMap<>();
			if (loaded != null) {
				// A key this build doesn't know (the other edition's, or a newer
				// build's) is kept, so switching jars doesn't erase its layout; a
				// hand-edited scale can be anything.
				loaded.forEach((key, position) -> {
					if (key != null && position != null) {
						position.scale = Float.isFinite(position.scale) ? Math.clamp(position.scale, 0.5f, 3f) : 1f;
						clean.put(key, position);
					}
				});
			}
			return new NexoHudLayout(clean);
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("Failed to read {}, starting with default HUD layout", PATH, e);
			return new NexoHudLayout(new HashMap<>());
		}
	}
}
