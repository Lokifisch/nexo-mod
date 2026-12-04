package dev.nexoclient.nexomod.util;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Album, tags and a note per screenshot, kept in {@code config/nexomod-screenshots.json} and keyed
 * by file name. A sidecar, so the PNGs themselves are never touched. Local only: nothing here is
 * sent anywhere.
 *
 * <p>Imports no Minecraft class and takes its path as an argument, so {@code tools/screenshots-check}
 * can drive it against a scratch directory. The file is never allowed to cost the player their notes:
 * writes go to a temp file moved over the real one; a file that is not valid JSON of the expected shape
 * is moved to {@code *.bad} before anything is written; one malformed entry is dropped without losing
 * its neighbours; and a file that exists but cannot be read switches saving off for the session.
 */
public final class NexoScreenshotMeta {
	private static final Logger LOGGER = LoggerFactory.getLogger("nexomod/screenshots");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final int VERSION = 1;

	public static final int MAX_TAGS = 12;
	public static final int MAX_TAG_LENGTH = 24;
	public static final int MAX_ALBUM_LENGTH = 40;
	public static final int MAX_NOTE_LENGTH = 500;

	/** What is kept about one screenshot. Always normalised: see {@link #info}. */
	public record Info(String album, List<String> tags, String note) {
		public static final Info EMPTY = new Info("", List.of(), "");

		public boolean isEmpty() {
			return album.isEmpty() && tags.isEmpty() && note.isEmpty();
		}
	}

	private final Path path;
	private final Map<String, Info> shots = new TreeMap<>();
	private boolean writable = true;

	public NexoScreenshotMeta(Path path) {
		this.path = path;
		load();
	}

	public synchronized Info get(String file) {
		return shots.getOrDefault(file, Info.EMPTY);
	}

	/** Stores {@code info} for {@code file} and writes the file; an empty one removes the entry. */
	public synchronized void set(String file, Info info) {
		Info clean = info(info.album(), String.join(",", info.tags()), info.note());
		if (clean.isEmpty() ? shots.remove(file) != null : !clean.equals(shots.put(file, clean))) {
			save();
		}
	}

	public synchronized void remove(String file) {
		if (shots.remove(file) != null) {
			save();
		}
	}

	/** True when every word of {@code query} appears in the file name, album, a tag or the note (case ignored). */
	public synchronized boolean matches(String file, String query) {
		Info info = get(file);
		String haystack = (file + "\n" + info.album() + "\n" + String.join("\n", info.tags()) + "\n" + info.note())
				.toLowerCase(Locale.ROOT);
		for (String word : query.toLowerCase(Locale.ROOT).strip().split("\\s+")) {
			if (!word.isEmpty() && !haystack.contains(word)) {
				return false;
			}
		}
		return true;
	}

	/** Trims, caps lengths and counts, and turns {@code tagText} ("a, B ,a") into distinct lower-case tags in order. */
	public static Info info(String album, String tagText, String note) {
		String cleanAlbum = cap(album == null ? "" : album.strip(), MAX_ALBUM_LENGTH);
		Set<String> tags = new LinkedHashSet<>();
		for (String tag : (tagText == null ? "" : tagText).split(",")) {
			String t = cap(tag.strip().toLowerCase(Locale.ROOT), MAX_TAG_LENGTH).strip();
			if (!t.isEmpty() && tags.size() < MAX_TAGS) {
				tags.add(t);
			}
		}
		return new Info(cleanAlbum, List.copyOf(tags), cap(note == null ? "" : note.strip(), MAX_NOTE_LENGTH));
	}

	private static String cap(String s, int max) {
		return s.length() <= max ? s : s.substring(0, max);
	}

	private void load() {
		if (!Files.exists(path)) {
			return;
		}
		String text;
		try {
			text = Files.readString(path, StandardCharsets.UTF_8);
		} catch (IOException e) {
			LOGGER.warn("Could not read {}; screenshot notes will not be saved this session", path, e);
			writable = false;
			return;
		}
		try {
			JsonObject root = JsonParser.parseString(text).getAsJsonObject();
			for (Map.Entry<String, JsonElement> entry : root.getAsJsonObject("shots").entrySet()) {
				try {
					JsonObject o = entry.getValue().getAsJsonObject();
					List<String> tags = new ArrayList<>();
					for (JsonElement tag : o.getAsJsonArray("tags")) {
						tags.add(tag.getAsString());
					}
					Info clean = info(string(o, "album"), String.join(",", tags), string(o, "note"));
					if (!clean.isEmpty()) {
						shots.put(entry.getKey(), clean);
					}
				} catch (RuntimeException skipped) {
					// One bad entry; the rest are still good.
				}
			}
		} catch (RuntimeException e) {
			LOGGER.warn("{} is not a screenshot notes file; keeping it as .bad and starting over", path, e);
			shots.clear();
			try {
				Files.move(path, path.resolveSibling(path.getFileName() + ".bad"), StandardCopyOption.REPLACE_EXISTING);
			} catch (IOException moveFailed) {
				LOGGER.warn("Could not move {} aside", path, moveFailed);
				writable = false;
			}
		}
	}

	private static String string(JsonObject o, String key) {
		try {
			return o.get(key).getAsString();
		} catch (RuntimeException missingOrWrongType) {
			return "";
		}
	}

	private void save() {
		if (!writable) {
			return;
		}
		JsonObject root = new JsonObject();
		root.addProperty("version", VERSION);
		JsonObject all = new JsonObject();
		for (Map.Entry<String, Info> entry : shots.entrySet()) {
			JsonObject o = new JsonObject();
			o.addProperty("album", entry.getValue().album());
			JsonArray tags = new JsonArray();
			entry.getValue().tags().forEach(tags::add);
			o.add("tags", tags);
			o.addProperty("note", entry.getValue().note());
			all.add(entry.getKey(), o);
		}
		root.add("shots", all);
		Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
		try {
			Files.createDirectories(path.toAbsolutePath().getParent());
			Files.writeString(tmp, GSON.toJson(root), StandardCharsets.UTF_8);
			try {
				Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (AtomicMoveNotSupportedException e) {
				Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (IOException e) {
			LOGGER.warn("Failed to save {}", path, e);
		}
	}
}
