package dev.nexoclient.nexomod.replay;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import javax.imageio.ImageIO;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.network.chat.Component;

import dev.nexoclient.nexomod.screen.NexoConfig;

/**
 * "Save the last 30 seconds": a rolling buffer of the screen, written out as an
 * MP4 when asked.
 *
 * <p>Every other tick the frame buffer is read back at reduced size and queued
 * to a worker that JPEG-encodes it into a ring held in memory, trimmed to
 * {@link #SECONDS} and to {@link #MAX_BYTES}. Nothing touches the disk until the
 * Save Replay key is pressed, and nothing is sent anywhere: the footage can
 * contain chat, coordinates and names, so it stays in memory and the file stays
 * local. There is no sound; the game's audio isn't reachable from here.
 *
 * <p>Saving pipes the buffered JPEGs into ffmpeg ({@link NexoReplayCommand}),
 * fetching a verified ffmpeg first if there is none ({@link NexoFfmpeg}).
 *
 * <p>Independent of Flashback: this records the picture, Flashback records
 * the world. Neither reads the other.
 */
public final class NexoReplay {
	private static final Logger LOGGER = LoggerFactory.getLogger("nexomod/replay");

	static final int SECONDS = 30;
	private static final int FPS = 10;
	/** One frame every this many client ticks (20 per second). */
	private static final int TICKS_PER_FRAME = 20 / FPS;
	/** The long side is brought down to about this many pixels: enough to read, cheap to hold. */
	private static final int TARGET_HEIGHT = 540;
	private static final long MAX_BYTES = 96L << 20;

	private record Frame(long millis, byte[] jpeg) {
	}

	/**
	 * Bumped whenever the buffer is cleared. A frame still being encoded when the
	 * player left a server or turned the buffer off carries the old value and is
	 * dropped, so footage from one world never turns up in the next one's clip.
	 */
	private static final AtomicInteger GENERATION = new AtomicInteger();
	private static final AtomicLong LAST_PROGRESS = new AtomicLong(System.currentTimeMillis());

	/** Guarded by itself. */
	private static final ArrayDeque<Frame> FRAMES = new ArrayDeque<>();
	private static volatile long bytes;

	private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "nexo-replay-encode");
		t.setDaemon(true);
		return t;
	});
	/** Frames handed to the worker and not yet encoded: past a few, the worker is behind and we drop instead of queueing memory. */
	private static final AtomicInteger PENDING = new AtomicInteger();
	private static final AtomicBoolean SAVING = new AtomicBoolean();

	private static KeyMapping saveKey;
	private static int ticks;

	private NexoReplay() {
	}

	public static void register() {
		saveKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.nexomod.replaySave",
				dev.nexoclient.nexomod.compat.NexoCompat.KEYBOARD, InputConstants.UNKNOWN.getValue(), KeyMapping.Category.MISC));
		ClientTickEvents.END_CLIENT_TICK.register(NexoReplay::tick);
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> clear());
	}

	private static void clear() {
		GENERATION.incrementAndGet();
		if (bytes == 0) {
			return;
		}
		synchronized (FRAMES) {
			FRAMES.clear();
			bytes = 0;
		}
	}

	private static void tick(Minecraft client) {
		while (saveKey.consumeClick()) {
			save(client);
		}
		if (!NexoConfig.get().replayEnabled() || client.level == null || client.player == null) {
			if (!NexoConfig.get().replayEnabled()) {
				clear();
			}
			return;
		}
		// Menus, chat and the inventory can show things that were never meant for a clip.
		if (client.gui.screen() != null || ++ticks % TICKS_PER_FRAME != 0) {
			return;
		}
		if (PENDING.get() > 3) {
			// A readback that never calls back must not turn capture off for the rest of the session.
			if (System.currentTimeMillis() - LAST_PROGRESS.get() > 5_000) {
				PENDING.set(0);
			}
			return;
		}
		int height = client.getWindow().getHeight();
		int factor = Math.max(1, (int) Math.ceil(height / (double) TARGET_HEIGHT));
		int generation = GENERATION.get();
		long captured = System.currentTimeMillis();
		PENDING.incrementAndGet();
		try {
			Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget(), factor, image -> {
				int width;
				int h;
				int[] abgr;
				try {
					width = image.getWidth();
					h = image.getHeight();
					abgr = image.getPixelsABGR();
				} catch (RuntimeException e) {
					PENDING.decrementAndGet();
					return;
				} finally {
					image.close();
				}
				WORKER.execute(() -> {
					try {
						byte[] jpeg = encode(width, h, abgr);
						if (generation == GENERATION.get()) {
							add(captured, jpeg);
						}
					} catch (IOException | RuntimeException e) {
						LOGGER.debug("Dropped a replay frame", e);
					} finally {
						PENDING.decrementAndGet();
						LAST_PROGRESS.set(System.currentTimeMillis());
					}
				});
			});
		} catch (RuntimeException e) {
			PENDING.decrementAndGet();
		}
	}

	/** Minecraft's pixels are ABGR; JPEG wants opaque RGB. */
	private static byte[] encode(int width, int height, int[] abgr) throws IOException {
		BufferedImage rgb = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
		int[] out = new int[abgr.length];
		for (int i = 0; i < abgr.length; i++) {
			int p = abgr[i];
			out[i] = ((p & 0xFF) << 16) | (p & 0xFF00) | ((p >> 16) & 0xFF);
		}
		rgb.setRGB(0, 0, width, height, out, 0, width);
		ByteArrayOutputStream jpeg = new ByteArrayOutputStream(width * height / 8);
		if (!ImageIO.write(rgb, "jpg", jpeg)) {
			throw new IOException("no JPEG writer");
		}
		return jpeg.toByteArray();
	}

	private static void add(long captured, byte[] jpeg) {
		long now = System.currentTimeMillis();
		synchronized (FRAMES) {
			FRAMES.addLast(new Frame(captured, jpeg));
			bytes += jpeg.length;
			while (!FRAMES.isEmpty() && (now - FRAMES.peekFirst().millis() > SECONDS * 1000L || bytes > MAX_BYTES)) {
				bytes -= FRAMES.pollFirst().jpeg().length;
			}
		}
	}

	private static void say(Minecraft client, String message) {
		client.execute(() -> {
			if (client.player != null) {
				client.player.sendSystemMessage(Component.literal(message));
			}
		});
	}

	private static void save(Minecraft client) {
		if (!NexoConfig.get().replayEnabled()) {
			say(client, "The replay buffer is off. Turn on Replay Buffer in the QoL menu.");
			return;
		}
		List<Frame> snapshot;
		synchronized (FRAMES) {
			snapshot = new ArrayList<>(FRAMES);
		}
		if (snapshot.size() < FPS) {
			say(client, "Not enough recorded yet.");
			return;
		}
		if (!SAVING.compareAndSet(false, true)) {
			say(client, "A replay is already being saved.");
			return;
		}
		Path folder = client.gameDirectory.toPath().toAbsolutePath().resolve("nexo-replays");
		Thread thread = new Thread(() -> {
			try {
				String ffmpeg = NexoFfmpeg.find().orElse(null);
				if (ffmpeg == null) {
					int mb = NexoFfmpeg.downloadMegabytes();
					say(client, mb == 0 ? "No ffmpeg found." : "Downloading ffmpeg (" + mb + " MB) from github.com, once. Your replay will save when it's done.");
					ffmpeg = NexoFfmpeg.download();
				}
				Files.createDirectories(folder);
				Path file = folder.resolve("nexo-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")) + ".mp4");
				run(ffmpeg, snapshot, file);
				say(client, "Saved replay: nexo-replays/" + file.getFileName());
			} catch (IOException e) {
				LOGGER.warn("Saving the replay failed", e);
				say(client, "Replay failed: " + e.getMessage());
			} finally {
				SAVING.set(false);
			}
		}, "nexo-replay-save");
		thread.setDaemon(true);
		thread.start();
	}

	private static void run(String ffmpeg, List<Frame> frames, Path file) throws IOException {
		Path log = file.resolveSibling(file.getFileName() + ".log");
		Process process = new ProcessBuilder(NexoReplayCommand.encode(ffmpeg, FPS, file.toString()))
				.redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(log.toFile()).start();
		// One deadline for writing and encoding together: a stalled ffmpeg would otherwise hold the save for good.
		java.util.concurrent.CompletableFuture.runAsync(process::destroyForcibly,
				java.util.concurrent.CompletableFuture.delayedExecutor(3, TimeUnit.MINUTES));
		boolean ok = false;
		try {
			try (OutputStream in = process.getOutputStream()) {
				for (Frame frame : frames) {
					in.write(frame.jpeg());
				}
			}
			ok = process.waitFor() == 0;
			if (!ok) {
				throw new IOException("ffmpeg failed: " + lastLine(log));
			}
		} catch (IOException e) {
			// A pipe that broke because ffmpeg died: say why ffmpeg died, not "Broken pipe".
			String why = lastLine(log);
			throw why.isEmpty() || e.getMessage() != null && e.getMessage().startsWith("ffmpeg failed")
					? e : new IOException("ffmpeg stopped: " + why, e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IOException("interrupted", e);
		} finally {
			process.destroyForcibly();
			if (!ok) {
				Files.deleteIfExists(file);
			}
			Files.deleteIfExists(log);
		}
	}

	private static String lastLine(Path log) {
		try {
			List<String> lines = Files.readAllLines(log);
			return lines.isEmpty() ? "" : lines.get(lines.size() - 1).strip();
		} catch (IOException e) {
			return "";
		}
	}
}
