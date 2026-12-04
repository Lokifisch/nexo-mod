package dev.nexoclient.nexomod.replay;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import dev.nexoclient.nexomod.util.NexoPaths;

/**
 * Finds an ffmpeg, or fetches one.
 *
 * <p>Looks first at the copy Nexo keeps in the shared data folder (so every
 * instance and the launcher use one), then at {@code ffmpeg} on the PATH.
 * Only if neither works does {@link #download} run, and only because the player
 * pressed Save Replay with the buffer on.
 *
 * <h2>What a download is allowed to do</h2>
 *
 * <p>One fixed HTTPS URL per platform, a pinned size and a pinned SHA-256: the
 * bytes are hashed as they arrive and thrown away unless every one of them
 * matches, so a swapped or tampered file never reaches disk as an executable.
 * Nothing the server says decides what is run. The URLs are permanent release
 * assets (a tagged GitHub release), not a "latest" link whose content changes;
 * the hashes are the digests GitHub reports for those exact assets. The only
 * thing sent is an ordinary GET, which shows the player's IP to GitHub.
 *
 * <p>To update ffmpeg: pick a new release asset, put its URL, size and digest
 * here together, and run {@code tools/replay-check/run.sh}.
 */
public final class NexoFfmpeg {
	private static final Logger LOGGER = LoggerFactory.getLogger("nexomod/ffmpeg");

	/** Where it comes from and what it must be. {@code entrySuffix} picks the executable out of the archive. */
	private record Source(String url, String sha256, long size, boolean zip, String entrySuffix) {
	}

	// BtbN FFmpeg-Builds, dated tag autobuild-2026-11-26-12-56, n8.1.3 (GPL, includes libx264).
	private static final Source LINUX = new Source(
			"https://github.com/BtbN/FFmpeg-Builds/releases/download/autobuild-2026-11-26-12-56/ffmpeg-n8.1.3-41-ga8029b6528-linux64-gpl-8.1.tar.xz",
			"f7520f98cfc98b6fe147716d709b8ff9f4d6d184ac1b203745cb6987f2dc62c3", 62_102_564L, false, "/bin/ffmpeg");

	// gyan.dev's builds as published on GyanD/codexffmpeg, release 9.1 (essentials, includes libx264).
	private static final Source WINDOWS = new Source(
			"https://github.com/GyanD/codexffmpeg/releases/download/9.1/ffmpeg-9.1-essentials_build.zip",
			"b9bbbb3acece000cbeec994f856649354e52c773807841e78908374b24d658fd", 119_467_219L, true, "/bin/ffmpeg.exe");

	private NexoFfmpeg() {
	}

	private static boolean windows() {
		return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
	}

	/** The pinned download for this machine, or null when there isn't one (macOS, ARM). */
	private static Source source() {
		String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
		if (!arch.equals("amd64") && !arch.equals("x86_64")) {
			return null;
		}
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		return os.contains("win") ? WINDOWS : os.contains("linux") ? LINUX : null;
	}

	private static Path managed() {
		return NexoPaths.sharedDataDir().resolve("ffmpeg").resolve(windows() ? "ffmpeg.exe" : "ffmpeg");
	}

	/** How big the download is, in whole megabytes, for the message shown before it starts; 0 when there is none. */
	public static int downloadMegabytes() {
		Source s = source();
		return s == null ? 0 : (int) Math.round(s.size() / 1_048_576.0);
	}

	/** A working ffmpeg: Nexo's own verified copy, else one found on the PATH. Never downloads. */
	public static Optional<String> find() {
		Path own = managed();
		if (Files.isRegularFile(own, java.nio.file.LinkOption.NOFOLLOW_LINKS) && matchesInstalled(own) && works(own.toString())) {
			return Optional.of(own.toString());
		}
		String onPath = onPath();
		return onPath != null && works(onPath) ? Optional.of(onPath) : Optional.empty();
	}

	/**
	 * The ffmpeg on the PATH as an absolute path, or null. Resolved here, never left to
	 * the OS: on Windows a bare {@code ffmpeg} is searched for in the current directory
	 * first, which is the game folder, so a planted {@code ffmpeg.exe} in an instance
	 * (from a modpack or a shared world) would otherwise run on every save. Empty and
	 * relative PATH entries are skipped for the same reason.
	 */
	private static String onPath() {
		String path = System.getenv("PATH");
		if (path == null) {
			return null;
		}
		String name = windows() ? "ffmpeg.exe" : "ffmpeg";
		for (String entry : path.split(java.util.regex.Pattern.quote(java.io.File.pathSeparator))) {
			if (entry.isBlank()) {
				continue;
			}
			Path dir = Path.of(entry);
			Path candidate = dir.resolve(name);
			if (dir.isAbsolute() && Files.isRegularFile(candidate) && Files.isExecutable(candidate)) {
				return candidate.toString();
			}
		}
		return null;
	}

	/** The sidecar written at install: the SHA-256 of the binary Nexo put there. A swapped or stale file doesn't match. */
	private static Path sidecar() {
		return managed().resolveSibling("ffmpeg.sha256");
	}

	private static boolean matchesInstalled(Path binary) {
		try {
			return Files.readString(sidecar()).strip().equals(sha256(binary));
		} catch (IOException e) {
			return false;
		}
	}

	private static String sha256(Path file) throws IOException {
		try (InputStream in = Files.newInputStream(file)) {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			byte[] buffer = new byte[1 << 16];
			int n;
			while ((n = in.read(buffer)) > 0) {
				digest.update(buffer, 0, n);
			}
			return HexFormat.of().formatHex(digest.digest());
		} catch (NoSuchAlgorithmException e) {
			throw new IOException("No SHA-256 available.", e);
		}
	}

	private static boolean works(String exe) {
		try {
			Process p = new ProcessBuilder(exe, "-hide_banner", "-version")
					.redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
			if (!p.waitFor(10, TimeUnit.SECONDS)) {
				p.destroyForcibly();
				return false;
			}
			return p.exitValue() == 0;
		} catch (IOException e) {
			return false;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return false;
		}
	}

	/**
	 * Downloads, verifies and unpacks ffmpeg into the shared data folder. Blocks, so call it off the
	 * client thread. Throws with a message fit to show the player.
	 */
	public static String download() throws IOException {
		Source source = source();
		if (source == null) {
			throw new IOException("No automatic ffmpeg for this system. Install ffmpeg yourself and it will be found on the PATH.");
		}
		Path target = managed();
		Files.createDirectories(target.getParent());
		// Fresh, owner-only names per download: two instances saving at once must not share a file.
		Path archive = Files.createTempFile(target.getParent(), "download-", ".part");
		Path binary = Files.createTempFile(target.getParent(), "ffmpeg-", ".part");
		try {
			fetch(source, archive);
			if (source.zip()) {
				unzip(archive, source.entrySuffix(), binary);
			} else {
				untar(archive, source.entrySuffix(), binary);
			}
			if (!windows() && !binary.toFile().setExecutable(true, true)) {
				throw new IOException("Could not make ffmpeg executable.");
			}
			if (!works(binary.toString())) {
				throw new IOException("The downloaded ffmpeg did not run.");
			}
			Files.move(binary, target, StandardCopyOption.REPLACE_EXISTING);
			Files.writeString(sidecar(), sha256(target));
			LOGGER.info("Installed ffmpeg at {}", target);
			return target.toString();
		} finally {
			Files.deleteIfExists(archive);
			Files.deleteIfExists(binary);
		}
	}

	/** Streams the pinned URL to {@code to}, hashing as it goes, and deletes it unless size and digest match. */
	private static void fetch(Source source, Path to) throws IOException {
		try (HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
				.connectTimeout(Duration.ofSeconds(20)).build()) {
			fetch(client, source, to);
		}
	}

	private static void fetch(HttpClient client, Source source, Path to) throws IOException {
		HttpRequest request = HttpRequest.newBuilder(URI.create(source.url())).timeout(Duration.ofMinutes(20))
				.header("User-Agent", "nexo-mod").GET().build();
		MessageDigest digest;
		try {
			digest = MessageDigest.getInstance("SHA-256");
		} catch (NoSuchAlgorithmException e) {
			throw new IOException("No SHA-256 available.", e);
		}
		try {
			HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
			if (response.statusCode() != 200) {
				throw new IOException("The ffmpeg download returned HTTP " + response.statusCode()
						+ ". Install ffmpeg yourself and it will be found on the PATH.");
			}
			long total = 0;
			try (InputStream in = response.body(); var out = Files.newOutputStream(to)) {
				// The request timeout only covers the headers; a body that stalls would hang the save for good.
				long[] lastRead = {System.nanoTime()};
				Thread watchdog = new Thread(() -> {
					try {
						while (true) {
							Thread.sleep(5_000);
							if (System.nanoTime() - lastRead[0] > 60_000_000_000L) {
								in.close();
								return;
							}
						}
					} catch (InterruptedException | IOException e) {
						// finished, or already closed
					}
				}, "nexo-ffmpeg-watchdog");
				watchdog.setDaemon(true);
				watchdog.start();
				byte[] buffer = new byte[1 << 16];
				int n;
				while ((n = in.read(buffer)) > 0) {
					lastRead[0] = System.nanoTime();
					total += n;
					if (total > source.size()) {
						throw new IOException("The ffmpeg download was larger than expected; discarded.");
					}
					digest.update(buffer, 0, n);
					out.write(buffer, 0, n);
				}
			}
			if (total != source.size()) {
				throw new IOException("The ffmpeg download was the wrong size; discarded.");
			}
			if (!HexFormat.of().formatHex(digest.digest()).equals(source.sha256())) {
				throw new IOException("The ffmpeg download did not match its checksum; discarded.");
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IOException("The ffmpeg download was interrupted.", e);
		}
	}

	private static void unzip(Path archive, String suffix, Path to) throws IOException {
		try (ZipFile zip = new ZipFile(archive.toFile())) {
			var entries = zip.entries();
			while (entries.hasMoreElements()) {
				ZipEntry entry = entries.nextElement();
				if (!entry.isDirectory() && entry.getName().endsWith(suffix)) {
					try (InputStream in = zip.getInputStream(entry)) {
						Files.copy(in, to, StandardCopyOption.REPLACE_EXISTING);
					}
					return;
				}
			}
		}
		throw new IOException("ffmpeg was not inside the downloaded archive.");
	}

	/** Linux archives are .tar.xz, which the JDK can't read; every desktop Linux has tar. */
	private static void untar(Path archive, String suffix, Path to) throws IOException {
		Process list = new ProcessBuilder("tar", "-tf", archive.toString()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
		String member = null;
		try (var reader = new java.io.BufferedReader(new java.io.InputStreamReader(list.getInputStream()))) {
			String line;
			while ((line = reader.readLine()) != null) {
				if (member == null && line.endsWith(suffix)) {
					member = line;
				}
			}
		}
		try {
			list.waitFor(2, TimeUnit.MINUTES);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IOException("Unpacking was interrupted.", e);
		}
		if (member == null) {
			throw new IOException("ffmpeg was not inside the downloaded archive.");
		}
		// The member name comes from the pinned archive, and is passed as one argument, not through a shell.
		Process extract = new ProcessBuilder("tar", "-xf", archive.toString(), "-O", "--", member)
				.redirectOutput(to.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
		try {
			if (!extract.waitFor(2, TimeUnit.MINUTES) || extract.exitValue() != 0) {
				extract.destroyForcibly();
				throw new IOException("Could not unpack ffmpeg (is tar installed?).");
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IOException("Unpacking was interrupted.", e);
		}
	}
}
