package dev.nexoclient.nexomod.screen;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * The QoL menu's search over individual settings, not just modules: a flat list of
 * "this setting lives on that screen" entries, each contributed by the option screen
 * that owns the row (their {@code indexSettings()} methods).
 *
 * <p>Hand-registered rather than scraped from the widgets: rows are built inside
 * per-screen lambdas that only run when the screen opens, so there is nothing to
 * walk until the player has already found the setting. The cost is that adding a
 * row means adding its line here too; a missing line only means search doesn't find
 * that row, never that the row breaks.
 *
 * <p>Built on first search, not at startup, so the screens' classes aren't loaded
 * for a player who never searches. Extra entries (Tactical's own screens, say) can be
 * added any time with {@link #register}.
 */
public final class NexoSettingsIndex {
	/**
	 * @param label what the row is called, matched against the search text
	 * @param where the screen it lives on, shown under the name
	 * @param open  builds that screen, given the one to return to
	 */
	public record Entry(Component label, Component where, Function<Screen, Screen> open) {
	}

	private static final List<Entry> ENTRIES = new ArrayList<>();
	private static boolean builtins;

	private NexoSettingsIndex() {
	}

	public static synchronized void register(Component label, Component where, Function<Screen, Screen> open) {
		ENTRIES.add(new Entry(label, where, open));
	}

	/** Entries whose label contains {@code needle} (already lower-cased), in registration order. */
	public static synchronized List<Entry> search(String needle) {
		if (!builtins) {
			builtins = true;
			NexoSettingsScreen.indexSettings();
			NexoAppearanceScreen.indexSettings();
			NexoPositionObscuringScreen.indexSettings();
			NexoChatScreen.indexSettings();
		}
		List<Entry> hits = new ArrayList<>();
		for (Entry entry : ENTRIES) {
			if (entry.label().getString().toLowerCase(Locale.ROOT).contains(needle)) {
				hits.add(entry);
			}
		}
		return hits;
	}
}
