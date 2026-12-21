package dev.nexoclient.nexomod.store;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.fabricmc.loader.api.FabricLoader;

import dev.nexoclient.nexomod.hotload.HotLoader;

/**
 * The jars in the mods folder. Off is the launcher's convention: a {@code .disabled} suffix,
 * which takes effect on the next start.
 */
final class Installed {
	private static final String OFF = ".disabled";
	/** Turning these off from inside the game would take the switch with it. */
	private static final Set<String> FIXED = Set.of("nexomod", "nexomod-legit", "fabric-api");

	record Mod(Path file, String id, String name, String version, boolean on, Set<String> depends, Set<String> breaks,
//#if >=26.4
			Set<String> provides, String environment) {
//#else
			Set<String> provides) {
//#endif
		boolean loaded() {
			return FabricLoader.getInstance().isModLoaded(id);
		}

		boolean fixed() {
			return FIXED.contains(id);
		}
	}

	private Installed() {
	}

	static Path folder() {
		return FabricLoader.getInstance().getGameDir().resolve("mods");
	}

	static List<Mod> list() {
		List<Mod> mods = new ArrayList<>();
		try (Stream<Path> files = Files.list(folder())) {
			for (Path file : files.toList()) {
				String name = file.getFileName().toString();
				boolean on = name.endsWith(".jar");
				if ((!on && !name.endsWith(".jar" + OFF)) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) continue;
				try (ZipFile zip = new ZipFile(file.toFile())) {
					var entry = zip.getEntry("fabric.mod.json");
					if (entry == null) continue;
					try (Reader in = new InputStreamReader(zip.getInputStream(entry), StandardCharsets.UTF_8)) {
						JsonObject json = JsonParser.parseReader(in).getAsJsonObject();
						String id = json.get("id").getAsString();
						mods.add(new Mod(file, id, Modrinth.plain(json.has("name") ? json.get("name").getAsString() : id),
								Modrinth.plain(json.has("version") ? json.get("version").getAsString() : ""), on,
//#if >=26.4
								keys(json, "depends"), keys(json, "breaks"), strings(json, "provides"),
								// Anything but a string must not cost the mod its row.
								json.get("environment") instanceof com.google.gson.JsonPrimitive side ? side.getAsString() : "*"));
//#else
								keys(json, "depends"), keys(json, "breaks"), strings(json, "provides")));
//#endif
					}
				} catch (IOException | RuntimeException unreadable) {
					// Not a mod we can describe, so not one we offer to switch.
				}
			}
		} catch (IOException e) {
			return List.of();
		}
		mods.sort(Comparator.comparing(mod -> mod.name().toLowerCase(java.util.Locale.ROOT)));
		return mods;
	}

	/** Why this switch would stop the next start: the other mod's name or id, or null. */
	static String blocker(Mod mod, boolean on) {
		List<Mod> all = list();
		if (on) {
			// Switched on, such a jar stops the next start altogether.
			String platform = HotLoader.wrongPlatform(mod.file());
			if (platform != null) return platform;
			Set<String> available = available(all, mod);
			for (Mod other : all) {
				if (other.on() && other.id().equals(mod.id())) return other.file().getFileName().toString();
				if (other.on() && mod.breaks().contains(other.id())) return other.name();
				if (other.on() && other.breaks().contains(mod.id())) return other.name();
			}
			available.addAll(mod.provides());
			available.add(mod.id());
			return mod.depends().stream().filter(id -> !available.contains(id)).findFirst().orElse(null);
		}
		Set<String> without = available(all, mod);
		return all.stream()
				.filter(other -> other.on() && !other.file().equals(mod.file()))
				.filter(other -> other.depends().stream().anyMatch(id -> !without.contains(id)
						&& (id.equals(mod.id()) || mod.provides().contains(id))))
				.map(Mod::name).findFirst().orElse(null);
	}

	/** Ids the next start will have, leaving {@code except} out. */
	private static Set<String> available(List<Mod> all, Mod except) {
		Set<String> ids = new HashSet<>();
		// Built-ins and nested libraries, which have no jar of their own in the folder.
		FabricLoader.getInstance().getAllMods().forEach(m -> ids.add(m.getMetadata().getId()));
		for (Mod other : all) {
			if (!other.on() || other.file().equals(except.file())) {
				ids.remove(other.id());
				ids.removeAll(other.provides());
			}
		}
		for (Mod other : all) {
			if (other.on() && !other.file().equals(except.file())) {
				ids.add(other.id());
				ids.addAll(other.provides());
			}
		}
		return ids;
	}

	private static Set<String> keys(JsonObject json, String key) {
		return json.has(key) ? Set.copyOf(json.getAsJsonObject(key).keySet()) : Set.of();
	}

	private static Set<String> strings(JsonObject json, String key) {
		Set<String> found = new HashSet<>();
		if (json.has(key)) json.getAsJsonArray(key).forEach(e -> found.add(e.getAsString()));
		return found;
	}

	/** Renames the file and returns where it is now. */
	static Path set(Mod mod, boolean on) throws IOException {
		String name = mod.file().getFileName().toString();
		Path target = mod.file().resolveSibling(on ? name.substring(0, name.length() - OFF.length()) : name + OFF);
		return Files.move(mod.file(), target);
	}

	static String sha512(Path file) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-512").digest(Files.readAllBytes(file)));
	}
}
