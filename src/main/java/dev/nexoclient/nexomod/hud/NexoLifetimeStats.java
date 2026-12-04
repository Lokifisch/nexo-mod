package dev.nexoclient.nexomod.hud;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Running totals of the HUD's per-session counters, one set per account (profile
 * UUID), kept in {@code nexomod-stats-lifetime.json} in the shared Nexo data dir.
 *
 * <p>Local only: nothing here is sent anywhere, and it records no server, world
 * or player names — just four numbers per account on this machine. It exists
 * because {@link NexoStatsHud}'s counters reset on every join.
 *
 * <p>Takes its path as an argument and imports no Minecraft class, so
 * {@code tools/stats-check} can drive it against a scratch directory.
 *
 * <p>The file is never allowed to cost the player their totals:
 * <ul>
 *   <li>writes go to a sibling temp file and are moved over the real one, so a
 *   crash mid-write leaves the old file whole;</li>
 *   <li>a file that is not valid JSON of the expected shape is moved to
 *   {@code *.bad} (kept for the player to look at) and the store starts empty;</li>
 *   <li>a single malformed or negative entry is dropped or clamped without
 *   losing its neighbours;</li>
 *   <li>a file that exists but cannot be <em>read</em> (permissions, I/O error)
 *   switches saving off for the session, since writing would replace data this
 *   process never saw.</li>
 * </ul>
 */
public final class NexoLifetimeStats {
	private static final Logger LOGGER = LoggerFactory.getLogger("nexomod/stats");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final int VERSION = 1;

	/** What one account has accumulated. Every field is a count, so never negative. */
	public record Totals(long playSeconds, long sessions, long deaths, long blocks) {
		public static final Totals ZERO = new Totals(0, 0, 0, 0);

		public Totals {
			playSeconds = Math.max(0, playSeconds);
			sessions = Math.max(0, sessions);
			deaths = Math.max(0, deaths);
			blocks = Math.max(0, blocks);
		}

		public Totals plus(Totals other) {
			return new Totals(NexoStatsFormat.addSaturating(playSeconds, other.playSeconds),
					NexoStatsFormat.addSaturating(sessions, other.sessions),
					NexoStatsFormat.addSaturating(deaths, other.deaths),
					NexoStatsFormat.addSaturating(blocks, other.blocks));
		}

		/** Field by field, the larger of the two. */
		public Totals max(Totals other) {
			return new Totals(Math.max(playSeconds, other.playSeconds), Math.max(sessions, other.sessions),
					Math.max(deaths, other.deaths), Math.max(blocks, other.blocks));
		}
	}

	private final Path path;
	private final Map<String, Totals> accounts = new HashMap<>();
	private boolean writable = true;

	public NexoLifetimeStats(Path path) {
		this.path = path;
		load();
	}

	public synchronized Totals totals(String account) {
		return accounts.getOrDefault(account, Totals.ZERO);
	}

	/** Adds {@code delta} to {@code account} and writes the file. */
	public synchronized void add(String account, Totals delta) {
		accounts.merge(account, delta, Totals::plus);
		save();
	}

	/**
	 * One-off move from the old per-instance location: each account's totals become the larger of
	 * the two files' (the old file is a subset of what the player did, never extra), the result is
	 * written, and only then is the old file deleted. An old file that can't be read is left alone.
	 */
	public synchronized void migrateFrom(Path legacy) {
		if (!writable || !Files.exists(legacy)) {
			return;
		}
		NexoLifetimeStats old = new NexoLifetimeStats(legacy);
		if (!old.writable) {
			return;
		}
		old.accounts.forEach((account, totals) -> accounts.merge(account, totals, Totals::max));
		if (save()) {
			try {
				Files.deleteIfExists(legacy);
			} catch (IOException e) {
				LOGGER.warn("Could not remove the old stats file {}", legacy, e);
			}
		}
	}

	private void load() {
		if (!Files.exists(path)) {
			return;
		}
		String text;
		try {
			text = Files.readString(path, StandardCharsets.UTF_8);
		} catch (IOException e) {
			LOGGER.warn("Could not read {}; lifetime stats will not be saved this session", path, e);
			writable = false;
			return;
		}
		try {
			JsonObject root = JsonParser.parseString(text).getAsJsonObject();
			for (Map.Entry<String, JsonElement> entry : root.getAsJsonObject("accounts").entrySet()) {
				try {
					JsonObject o = entry.getValue().getAsJsonObject();
					accounts.put(entry.getKey(), new Totals(number(o, "playSeconds"), number(o, "sessions"),
							number(o, "deaths"), number(o, "blocks")));
				} catch (RuntimeException skipped) {
					// One bad account entry; the rest are still good.
				}
			}
		} catch (RuntimeException e) {
			LOGGER.warn("{} is not a lifetime stats file; keeping it as .bad and starting over", path, e);
			accounts.clear();
			try {
				Files.move(path, path.resolveSibling(path.getFileName() + ".bad"), StandardCopyOption.REPLACE_EXISTING);
			} catch (IOException moveFailed) {
				LOGGER.warn("Could not move {} aside", path, moveFailed);
			}
		}
	}

	private static long number(JsonObject o, String key) {
		try {
			return Math.max(0, o.get(key).getAsLong());
		} catch (RuntimeException missingOrWrongType) {
			return 0;
		}
	}

	private boolean save() {
		if (!writable) {
			return false;
		}
		JsonObject root = new JsonObject();
		root.addProperty("version", VERSION);
		JsonObject all = new JsonObject();
		// Sorted, so the file only changes where a number does.
		for (Map.Entry<String, Totals> entry : new TreeMap<>(accounts).entrySet()) {
			Totals t = entry.getValue();
			JsonObject o = new JsonObject();
			o.addProperty("playSeconds", t.playSeconds());
			o.addProperty("sessions", t.sessions());
			o.addProperty("deaths", t.deaths());
			o.addProperty("blocks", t.blocks());
			all.add(entry.getKey(), o);
		}
		root.add("accounts", all);
		Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
		try {
			Files.createDirectories(path.toAbsolutePath().getParent());
			Files.writeString(tmp, GSON.toJson(root), StandardCharsets.UTF_8);
			try {
				Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (AtomicMoveNotSupportedException e) {
				Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
			}
			return true;
		} catch (IOException e) {
			LOGGER.warn("Failed to save {}", path, e);
			return false;
		}
	}
}
