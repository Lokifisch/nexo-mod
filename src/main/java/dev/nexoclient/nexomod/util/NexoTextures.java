//#only >=26.4
package dev.nexoclient.nexomod.util;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.MipmapStrategy;
import net.minecraft.client.renderer.texture.TextureContents;
import net.minecraft.client.renderer.texture.TextureProvider2d;
import net.minecraft.client.resources.metadata.texture.TextureMetadataSection;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * Minecraft 26.4 removed {@code DynamicTexture}; a texture is now a provider the
 * manager asks for its pixels. This registers an in-memory image under {@code id}.
 * <p>
 * The manager asks again on every resource reload (a server pack, F3+T) and closes what it was
 * given after each upload, so handing out the same {@link NativeImage} twice hands out freed
 * memory and crashes the reload. The pixels are kept on the Java heap instead and a fresh image
 * is built per request. {@code image} is consumed here: the caller must not use it afterwards.
 */
public final class NexoTextures {
	private NexoTextures() {
	}

	public static void register(Identifier id, NativeImage image) {
		int width = image.getWidth();
		int height = image.getHeight();
		int[] pixels;
		try {
			pixels = image.getPixelsABGR();
		} finally {
			image.close();
		}
		Minecraft.getInstance().getTextureManager().registerProvider(id, new TextureProvider2d() {
			@Override
			public TextureContents prepareState(ResourceManager resources, Identifier location) {
				NativeImage copy = new NativeImage(width, height, false);
				try {
					for (int i = 0; i < pixels.length; i++) {
						copy.setPixelABGR(i % width, i / width, pixels[i]);
					}
				} catch (RuntimeException e) {
					copy.close();
					throw e;
				}
				// shortcut: per-pixel copy, a bulk write if many large textures make a reload stutter
				return new TextureContents(copy, new TextureMetadataSection(false, false, MipmapStrategy.AUTO, 0F));
			}
		});
	}
}
