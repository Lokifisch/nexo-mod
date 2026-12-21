package dev.nexoclient.nexomod.screen;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import com.mojang.blaze3d.platform.NativeImage;

import net.minecraft.client.Minecraft;
//#if >=26.4
import dev.nexoclient.nexomod.util.NexoTextures;
//#else
import net.minecraft.client.renderer.texture.DynamicTexture;
//#endif
import net.minecraft.resources.Identifier;

import dev.nexoclient.nexomod.NexoMod;

/**
 * Screenshots as GPU textures for the screenshot manager: decoded and downscaled off the render thread
 * (a 4K PNG takes long enough to be felt), registered on it, and the least recently drawn released once
 * more than {@code capacity} are held. A texture drawn in the latest frame is never released, so a window
 * showing more cards than the capacity grows past it rather than reloading what it is drawing. Asked for
 * only what is on screen, so a folder of thousands costs nothing until it is scrolled to. The owner calls
 * {@link #nextFrame()} once per frame and {@link #release()} when it is hidden or done.
 *
 * <p>Everything but the decoding runs on the client thread, so none of this is locked.
 */
final class NexoShotTextures {
	/** A decoded, uploaded screenshot and the size it was scaled to. */
	record Tex(Identifier id, int width, int height) {
	}

	private static final class Entry {
		final Tex tex;
		long used;

		Entry(Tex tex, long used) {
			this.tex = tex;
			this.used = used;
		}
	}

	private static final ExecutorService POOL = Executors.newSingleThreadExecutor(runnable -> {
		Thread thread = new Thread(runnable, "nexomod screenshot decode");
		thread.setDaemon(true);
		return thread;
	});
	private static final AtomicInteger COUNTER = new AtomicInteger();
	/** Refuses anything past this before decoding it: the manager reads whatever is in the folder. */
	private static final long MAX_FILE_BYTES = 128L << 20;
	private static final int MAX_SIDE = 16384;
	/** Decoding allocates about 4 bytes a pixel (3x that for 16-bit PNGs, which stb widens first); this caps it near 256 MiB. */
	private static final long MAX_WEIGHTED_PIXELS = 64L << 20;
	/** A queued decode is skipped when its file was last asked for more than this many frames ago. */
	private static final int STALE_FRAMES = 3;

	private final int maxSide;
	private int capacity;
	/** Access-ordered, so the first entry is the one drawn longest ago. */
	private final Map<Path, Entry> ready = new LinkedHashMap<>(16, 0.75F, true);
	/** Queued or decoding, with the frame each was last asked for in; read by the decode thread. */
	private final Map<Path, Long> loading = new ConcurrentHashMap<>();
	private final Set<Path> failed = new HashSet<>();
	private volatile long frame;
	/** Bumped by {@link #release()}: work started before it is thrown away. */
	private volatile int generation;

	NexoShotTextures(int maxSide, int capacity) {
		this.maxSide = maxSide;
		this.capacity = capacity;
	}

	/** Called once at the start of each frame drawn with these textures. */
	void nextFrame() {
		frame = frame + 1;
	}

	/** How many to keep; the owner sets it from what fits on screen. */
	void capacity(int capacity) {
		this.capacity = capacity;
	}

	/** The texture for {@code file} if it is ready; otherwise null, and it starts loading (unless it failed). */
	Tex get(Path file) {
		Entry entry = ready.get(file);
		if (entry != null) {
			entry.used = frame;
			return entry.tex;
		}
		if (failed.contains(file) || loading.put(file, frame) != null) {
			return null;
		}
		int started = generation;
		Minecraft mc = Minecraft.getInstance();
		POOL.execute(() -> {
			if (started != generation) {
				return;
			}
			Long asked = loading.get(file);
			if (asked == null || frame - asked > STALE_FRAMES) {
				// Scrolled away or the screen went: nobody wants it now.
				mc.execute(() -> accept(file, started, null, false));
				return;
			}
			NativeImage image = null;
			boolean broken = false;
			try {
				image = decode(file, maxSide);
			} catch (IOException | RuntimeException e) {
				broken = true;
				NexoMod.LOGGER.debug("screenshot manager: could not read {}", file, e);
			}
			NativeImage decoded = image;
			boolean bad = broken;
			mc.execute(() -> accept(file, started, decoded, bad));
		});
		return null;
	}

	/** Whether {@code file} could not be read (corrupt, gone, too large), as opposed to still loading. */
	boolean failed(Path file) {
		return failed.contains(file);
	}

	private void accept(Path file, int started, NativeImage image, boolean broken) {
		if (started != generation) {
			if (image != null) {
				image.close();
			}
			return;
		}
		loading.remove(file);
		if (image == null) {
			if (broken) {
				failed.add(file);
			}
			return;
		}
		Identifier id = Identifier.fromNamespaceAndPath("nexomod", "screenshots/t" + COUNTER.incrementAndGet());
		Tex tex = new Tex(id, image.getWidth(), image.getHeight());
//#if >=26.4
		NexoTextures.register(id, image);
//#else
		Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(id::toString, image));
//#endif
		Entry old = ready.put(file, new Entry(tex, frame));
		if (old != null) {
			Minecraft.getInstance().getTextureManager().release(old.tex.id());
		}
		for (Iterator<Entry> it = ready.values().iterator(); ready.size() > capacity && it.hasNext();) {
			Entry candidate = it.next();
			if (candidate.used != frame) {
				Minecraft.getInstance().getTextureManager().release(candidate.tex.id());
				it.remove();
			}
		}
	}

	/** Forgets one file, after it was deleted or changed. */
	void drop(Path file) {
		Entry entry = ready.remove(file);
		if (entry != null) {
			Minecraft.getInstance().getTextureManager().release(entry.tex.id());
		}
		failed.remove(file);
	}

	/**
	 * Frees every texture and abandons queued and running decodes. Safe to use again afterwards: the next
	 * {@link #get} loads from scratch, so a screen can release when hidden and reload when shown.
	 */
	void release() {
		generation = generation + 1;
		for (Entry entry : ready.values()) {
			Minecraft.getInstance().getTextureManager().release(entry.tex.id());
		}
		ready.clear();
		loading.clear();
		failed.clear();
	}

	/** Reads a PNG, checking its header before decoding, and scales it so neither side passes {@code maxSide}. */
	private static NativeImage decode(Path file, int maxSide) throws IOException {
		if (Files.size(file) > MAX_FILE_BYTES) {
			throw new IOException("too large");
		}
		byte[] bytes = Files.readAllBytes(file);
		// Sized from the header first: a PNG claiming a huge size would otherwise be decoded at that size.
		if (bytes.length < 26 || bytes[12] != 'I' || bytes[13] != 'H' || bytes[14] != 'D' || bytes[15] != 'R') {
			throw new IOException("not a PNG");
		}
		int w = ByteBuffer.wrap(bytes, 16, 4).getInt();
		int h = ByteBuffer.wrap(bytes, 20, 4).getInt();
		if (w < 1 || h < 1 || w > MAX_SIDE || h > MAX_SIDE) {
			throw new IOException("bad size " + w + "x" + h);
		}
		int bitDepth = bytes[24];
		if ((long) w * h * (bitDepth == 16 ? 3 : 1) > MAX_WEIGHTED_PIXELS) {
			throw new IOException("too many pixels " + w + "x" + h + " at " + bitDepth + " bits");
		}
		NativeImage source = NativeImage.read(bytes);
		if (Math.max(w, h) <= maxSide) {
			return source;
		}
		try {
			double scale = (double) maxSide / Math.max(w, h);
			NativeImage scaled = new NativeImage(Math.max(1, (int) Math.round(w * scale)), Math.max(1, (int) Math.round(h * scale)), false);
			try {
				source.resizeSubRectTo(0, 0, w, h, scaled);
			} catch (RuntimeException e) {
				scaled.close();
				throw e;
			}
			return scaled;
		} finally {
			source.close();
		}
	}
}
