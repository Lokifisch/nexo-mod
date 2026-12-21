package dev.nexoclient.nexomod.store;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.zip.ZipFile;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import com.twelvemonkeys.imageio.plugins.webp.WebPImageReaderSpi;

import net.minecraft.client.Minecraft;
//#if >=26.4
import dev.nexoclient.nexomod.util.NexoTextures;
//#else
import net.minecraft.client.renderer.texture.DynamicTexture;
//#endif
import net.minecraft.resources.Identifier;

import dev.nexoclient.nexomod.NexoMod;

/**
 * Mod icons as textures: from Modrinth for search results, from the jar itself for installed mods.
 * Both are untrusted pictures, so their bytes and dimensions are limited before decoding.
 */
final class Icons {
	static final int SIZE = 64;
	private static final int MAX_BYTES = 1 << 20;
	private static final int MAX_SIDE = 2048;
	private static final Semaphore WORKERS = new Semaphore(4);
	/** Game thread only. A key with a null value is loading or has failed. */
	private static final Map<String, Identifier> ready = new HashMap<>();
	private static int next;

	private interface Source {
		byte[] read() throws Exception;
	}

	private Icons() {
	}

	/** Null until it has loaded, or if there is none. */
	static Identifier remote(String url) {
		return url.startsWith("https://cdn.modrinth.com/") ? get(url, () -> Modrinth.icon(url)) : null;
	}

	static Identifier jar(Path jar) {
		return get(jar.toString(), () -> {
			try (ZipFile zip = new ZipFile(jar.toFile())) {
				JsonElement icon;
				try (InputStream in = zip.getInputStream(zip.getEntry("fabric.mod.json"))) {
					icon = JsonParser.parseString(new String(in.readNBytes(MAX_BYTES), java.nio.charset.StandardCharsets.UTF_8))
							.getAsJsonObject().get("icon");
				}
				if (icon == null) return null;
				// Either one path or one per size.
				String path = icon.isJsonPrimitive() ? icon.getAsString()
						: icon.getAsJsonObject().entrySet().iterator().next().getValue().getAsString();
				var entry = zip.getEntry(path);
				if (entry == null) return null;
				try (InputStream in = zip.getInputStream(entry)) {
					return in.readNBytes(MAX_BYTES);
				}
			}
		});
	}

	private static Identifier get(String key, Source source) {
		if (ready.containsKey(key)) return ready.get(key);
		ready.put(key, null);
		Thread.ofVirtual().name("nexo-mod-icon").start(() -> {
			try {
				WORKERS.acquire();
				BufferedImage image;
				try {
					byte[] bytes = source.read();
					image = bytes == null ? null : decode(bytes);
				} finally {
					WORKERS.release();
				}
				if (image == null) return;
				Minecraft.getInstance().execute(() -> register(key, image));
			} catch (Exception e) {
				NexoMod.LOGGER.debug("[nexomod] No icon for {}.", key, e);
			}
		});
		return null;
	}

	/** PNG and friends through the JDK, WebP (most of Modrinth) through TwelveMonkeys; scaled to {@link #SIZE}. */
	private static BufferedImage decode(byte[] bytes) throws Exception {
		try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
			boolean webp = bytes.length > 12 && bytes[0] == 'R' && bytes[1] == 'I' && bytes[8] == 'W' && bytes[9] == 'E';
			ImageReader reader;
			if (webp) {
				// Made directly: the JDK's registry does not see classes the mod loader holds.
				reader = new WebPImageReaderSpi().createReaderInstance(null);
			} else {
				var readers = ImageIO.getImageReaders(in);
				if (!readers.hasNext()) return null;
				reader = readers.next();
			}
			try {
				reader.setInput(in);
				if (reader.getWidth(0) > MAX_SIDE || reader.getHeight(0) > MAX_SIDE) return null;
				BufferedImage full = reader.read(0);
				BufferedImage small = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
				Graphics2D graphics = small.createGraphics();
				graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
				graphics.drawImage(full, 0, 0, SIZE, SIZE, null);
				graphics.dispose();
				return small;
			} finally {
				reader.dispose();
			}
		}
	}

	private static void register(String key, BufferedImage image) {
		NativeImage pixels = new NativeImage(SIZE, SIZE, false);
		for (int y = 0; y < SIZE; y++) {
			for (int x = 0; x < SIZE; x++) pixels.setPixel(x, y, image.getRGB(x, y));
		}
		Identifier id = Identifier.fromNamespaceAndPath(NexoMod.MOD_ID, "storeicon/" + next++);
//#if >=26.4
		NexoTextures.register(id, pixels);
//#else
		Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(id::toString, pixels));
//#endif
		ready.put(key, id);
	}
}
