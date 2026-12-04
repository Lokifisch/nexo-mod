package dev.nexoclient.nexomod.store;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.SharedConstants;

import dev.nexoclient.nexomod.hotload.HotLoader;

/**
 * Search and downloads from Modrinth, for Fabric on this game version. Blocking.
 * HTTPS to Modrinth's two hosts only, no redirects, size limits, SHA-512 on every file.
 */
final class Modrinth {
	private static final String API = "https://api.modrinth.com/v2/";
	private static final String CDN = "https://cdn.modrinth.com/data/";
	private static final int MAX_JAR = 128 * 1024 * 1024;
	private static final int MAX_JSON = 4 * 1024 * 1024;
	private static final int MAX_PROJECTS = 64;

	record Hit(String id, String slug, String title, String author, String description, long downloads, String icon) {
	}

	/** One file an install would add, as shown to the player before anything is downloaded. */
	/** {@code depth}: how far down the dependency tree, 0 for the project asked for. */
	record Item(String title, long downloads, Instant published, String url, String file, String sha512, int depth) {
		/**
		 * Nothing can tell a malicious upload from a good one. A little-used project or a file
		 * uploaded days ago has had the fewest eyes on it, so those are marked.
		 */
		boolean risky() {
			return downloads < 5_000 || published.isAfter(Instant.now().minus(Duration.ofDays(7)));
		}

		@Override
		public String toString() {
			return title;
		}
	}

	/** A verified jar in {@code mods}, with the hash it must still have when it is loaded. */
	record Jar(Path path, String sha512) {
	}

	private Modrinth() {
	}

	private static String encode(String text) {
		return URLEncoder.encode(text, StandardCharsets.UTF_8);
	}

	private static String game() {
		return SharedConstants.getCurrentVersion().name();
	}

	/** Names come from the network and must not carry formatting codes into the consent dialog. */
	static String plain(String text) {
		return text.replaceAll("[\u00a7\\p{Cntrl}\\p{Cf}]", "");
	}

	private static HttpClient client() {
		return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NEVER).build();
	}

	/** Client-side Fabric mods for this version; an empty query lists the most downloaded. */
	static List<Hit> search(String query) throws Exception {
		String facets = "[[\"project_type:mod\"],[\"categories:fabric\"],[\"versions:" + game()
				+ "\"],[\"client_side:required\",\"client_side:optional\"]]";
		try (HttpClient http = client()) {
			JsonObject found = JsonParser.parseString(json(http, API + "search?limit=40&query=" + encode(query)
					+ "&index=" + (query.isBlank() ? "downloads" : "relevance") + "&facets=" + encode(facets))).getAsJsonObject();
			List<Hit> hits = new ArrayList<>();
			for (JsonElement entry : found.getAsJsonArray("hits")) {
				JsonObject hit = entry.getAsJsonObject();
				hits.add(new Hit(hit.get("project_id").getAsString(), hit.get("slug").getAsString(),
						plain(hit.get("title").getAsString()), plain(hit.get("author").getAsString()),
						plain(hit.get("description").getAsString()), hit.get("downloads").getAsLong(),
						hit.has("icon_url") && !hit.get("icon_url").isJsonNull() ? hit.get("icon_url").getAsString() : ""));
			}
			return hits;
		}
	}

	static byte[] icon(String url) throws Exception {
		try (HttpClient http = client()) {
			return fetch(http, url, 1 << 20);
		}
	}

	/** The project and its required dependencies, dependencies first. Downloads no mod. */
	static List<Item> plan(String project) throws Exception {
		try (HttpClient http = client()) {
			List<Item> items = new ArrayList<>();
			plan(http, project, 0, new HashSet<>(), items);
			return items;
		}
	}

	private static void plan(HttpClient http, String project, int depth, Set<String> seen, List<Item> items) throws Exception {
		if (!project.matches("[A-Za-z0-9_-]+")) throw new IOException("Unexpected project id: " + project);
		if (!seen.add(project)) return;
		if (seen.size() > MAX_PROJECTS) throw new IOException("Too many dependencies.");
		JsonObject about = JsonParser.parseString(json(http, API + "project/" + project)).getAsJsonObject();
		// A dependency the game already has; checked again by mod id after the download.
		if (seen.size() > 1 && FabricLoader.getInstance().isModLoaded(about.get("slug").getAsString())) return;
		JsonArray versions = JsonParser.parseString(json(http, API + "project/" + project + "/version?loaders="
				+ encode("[\"fabric\"]") + "&game_versions=" + encode("[\"" + game() + "\"]"))).getAsJsonArray();
		if (versions.isEmpty()) throw new IOException("No build of " + project + " for " + game());
		// Newest first; a release if there is one.
		JsonObject version = versions.get(0).getAsJsonObject();
		for (JsonElement entry : versions) {
			if (entry.getAsJsonObject().get("version_type").getAsString().equals("release")) {
				version = entry.getAsJsonObject();
				break;
			}
		}
		for (JsonElement entry : version.getAsJsonArray("dependencies")) {
			JsonObject dependency = entry.getAsJsonObject();
			if (!dependency.get("dependency_type").getAsString().equals("required")) continue;
			String needed = text(dependency, "project_id");
			// Some name only a version; its project is what has to be there.
			String exact = text(dependency, "version_id");
			if (needed == null && exact != null && exact.matches("[A-Za-z0-9]+")) {
				needed = text(JsonParser.parseString(json(http, API + "version/" + exact)).getAsJsonObject(), "project_id");
			}
			if (needed != null) plan(http, needed, depth + 1, seen, items);
		}
		JsonArray files = version.getAsJsonArray("files");
		if (files.isEmpty()) throw new IOException("No file for " + project);
		JsonObject file = files.get(0).getAsJsonObject();
		for (JsonElement entry : files) {
			if (entry.getAsJsonObject().get("primary").getAsBoolean()) file = entry.getAsJsonObject();
		}
		String url = file.get("url").getAsString();
		String name = file.get("filename").getAsString();
		if (!url.startsWith(CDN) || !name.matches("[A-Za-z0-9_][A-Za-z0-9+._()\\[\\] -]*\\.jar")) {
			throw new IOException("Unexpected download: " + url);
		}
		items.add(new Item(plain(about.get("title").getAsString()), about.get("downloads").getAsLong(),
				Instant.parse(version.get("date_published").getAsString()), url, name,
				file.getAsJsonObject("hashes").get("sha512").getAsString(), depth));
	}

	private static String text(JsonObject object, String key) {
		JsonElement value = object.get(key);
		return value == null || value.isJsonNull() ? null : value.getAsString();
	}

	/**
	 * Downloads exactly the listed files, skipping mods the game already has. All are verified in a
	 * staging folder first; only a set that can start together reaches {@code mods}.
	 */
	static List<Jar> install(List<Item> items, Path mods) throws Exception {
		Files.createDirectories(mods);
		// Beside mods, normally the same filesystem; Fabric does not read it.
		Path staging = Files.createTempDirectory(mods.toAbsolutePath().getParent(), "nexo-staging");
		List<Jar> staged = new ArrayList<>();
		List<Jar> placed = new ArrayList<>();
		try (HttpClient http = client()) {
			for (Item item : items) {
				download(http, item, mods, staging, staged);
			}
			HotLoader.checkSet(staged.stream().map(Jar::path).toList());
			try {
				for (Jar jar : staged) {
					Path target = mods.resolve(jar.path().getFileName());
					// Fails rather than replaces.
					Files.move(jar.path(), target);
					placed.add(new Jar(target, jar.sha512()));
				}
			} catch (IOException e) {
				for (Jar jar : placed) Files.deleteIfExists(jar.path());
				throw e;
			}
			requireStarts(placed);
			return placed;
		} finally {
			for (Jar jar : staged) Files.deleteIfExists(jar.path());
			Files.deleteIfExists(staging);
		}
	}

	private static void download(HttpClient http, Item item, Path mods, Path staging, List<Jar> staged) throws Exception {
		byte[] jar = fetch(http, item.url(), MAX_JAR);
		if (!sha512(jar).equals(item.sha512())) throw new IOException("Download did not match Modrinth's hash.");
		String id = modId(jar);
		if (id == null) throw new IOException(item.file() + " is not a Fabric mod.");
		if (FabricLoader.getInstance().isModLoaded(id)) return;
		// Present but not loaded is the player's to deal with, never replaced or run from here.
		absent(mods, id, item.file());
		Path file = staging.resolve(item.file());
		Files.write(file, jar);
		staged.add(new Jar(file, item.sha512()));
	}

	/** A jar the player picked, read once so that what was asked about is what gets installed. */
	record Local(String file, String id, byte[] bytes, String sha512) {
	}

	static Local read(Path source) throws Exception {
		String name = source.getFileName().toString();
		if (!name.toLowerCase(java.util.Locale.ROOT).endsWith(".jar") || !Files.isRegularFile(source)) {
			throw new IOException(name + " is not a .jar file");
		}
		// Fabric skips dot files on startup, so the mod would vanish after a restart.
		if (name.startsWith(".")) throw new IOException(name + " starts with a dot; rename it first");
		if (Files.size(source) > MAX_JAR) throw new IOException(name + " is too big");
		byte[] bytes = Files.readAllBytes(source);
		String id = modId(bytes);
		if (id == null) throw new IOException(name + " is not a Fabric mod");
		if (FabricLoader.getInstance().isModLoaded(id)) throw new IOException(id + " is already installed");
		// The game only reads names ending in a lower-case .jar.
		return new Local(name.substring(0, name.length() - 4) + ".jar", id, bytes, sha512(bytes));
	}

	/** Puts picked jars into {@code mods}, all or none, after the same checks as a download. */
	static List<Jar> place(List<Local> picked, Path mods) throws Exception {
		Files.createDirectories(mods);
		Path staging = Files.createTempDirectory(mods.toAbsolutePath().getParent(), "nexo-staging");
		List<Path> staged = new ArrayList<>();
		List<Jar> placed = new ArrayList<>();
		try {
			Set<String> ids = new HashSet<>();
			for (Local local : picked) {
				if (!ids.add(local.id())) throw new IOException("Two files of " + local.id());
				absent(mods, local.id(), local.file());
				Path file = staging.resolve(local.file());
				Files.write(file, local.bytes());
				staged.add(file);
			}
			HotLoader.checkSet(staged);
			try {
				for (int i = 0; i < staged.size(); i++) {
					Path target = mods.resolve(staged.get(i).getFileName());
					Files.move(staged.get(i), target);
					placed.add(new Jar(target, picked.get(i).sha512()));
				}
			} catch (IOException e) {
				for (Jar jar : placed) Files.deleteIfExists(jar.path());
				throw e;
			}
			requireStarts(placed);
			return placed;
		} finally {
			for (Path file : staged) Files.deleteIfExists(file);
			Files.deleteIfExists(staging);
		}
	}

	/** A mod switched off this session is still loaded, but will be gone on the next start. Undoes the placing. */
	private static void requireStarts(List<Jar> placed) throws IOException {
		String off = switchedOff(Installed.list(), placed);
		if (off == null) return;
		for (Jar jar : placed) Files.deleteIfExists(jar.path());
		throw new IOException("Switch " + off + " on first (or restart if you removed it); a new mod needs it.");
	}

	private static String switchedOff(List<Installed.Mod> mods, List<Jar> placed) {
		for (Installed.Mod added : mods) {
			if (placed.stream().noneMatch(j -> j.path().getFileName().equals(added.file().getFileName()))) continue;
			for (String need : added.depends()) {
				boolean on = mods.stream().anyMatch(m -> m.on() && m.id().equals(need));
				if (!on && mods.stream().anyMatch(m -> !m.on() && m.id().equals(need))) return need;
			}
		}
		return null;
	}

	/** Two jars of one mod stop the game from starting. */
	private static void absent(Path mods, String id, String file) throws IOException {
		if (Files.exists(mods.resolve(file))) throw new IOException(file + " is already there; restart to use it.");
		try (Stream<Path> present = Files.list(mods)) {
			for (Path other : present.filter(p -> p.toString().endsWith(".jar") || p.toString().endsWith(".jar.disabled")).toList()) {
				if (id.equals(modId(Files.readAllBytes(other)))) {
					throw new IOException(id + " is already in mods as " + other.getFileName());
				}
			}
		}
	}

	private static String sha512(byte[] bytes) throws NoSuchAlgorithmException {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-512").digest(bytes));
	}

	/** Null for anything that is not a readable Fabric mod. */
	private static String modId(byte[] jar) throws IOException {
		try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(jar))) {
			for (ZipEntry entry = in.getNextEntry(); entry != null; entry = in.getNextEntry()) {
				if (!entry.getName().equals("fabric.mod.json")) continue;
				try {
					return JsonParser.parseString(new String(in.readNBytes(MAX_JSON), StandardCharsets.UTF_8)).getAsJsonObject()
							.get("id").getAsString();
				} catch (RuntimeException e) {
					return null;
				}
			}
		}
		return null;
	}

	private static String json(HttpClient http, String url) throws Exception {
		return new String(fetch(http, url, MAX_JSON), StandardCharsets.UTF_8);
	}

	/** The request timeout stops at the headers, so the whole transfer gets its own limit. */
	private static byte[] fetch(HttpClient http, String url, int limit) throws Exception {
		HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(60))
				.header("User-Agent", "nexomod").build();
		var transfer = http.sendAsync(request, HttpResponse.BodyHandlers.ofInputStream()).thenApply(response -> {
			try (InputStream body = response.body()) {
				if (response.statusCode() != 200) throw new IOException("Modrinth answered " + response.statusCode());
				byte[] bytes = body.readNBytes(limit + 1);
				if (bytes.length > limit) throw new IOException("Modrinth sent too much.");
				return bytes;
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		});
		try {
			return transfer.get(3, TimeUnit.MINUTES);
		} catch (TimeoutException e) {
			// Otherwise closing the client waits for the stalled transfer.
			http.shutdownNow();
			throw e;
		}
	}
}
