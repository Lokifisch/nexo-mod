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
 * The manager owns {@code image} from here on, as it did with DynamicTexture.
 */
public final class NexoTextures {
	private NexoTextures() {
	}

	public static void register(Identifier id, NativeImage image) {
		Minecraft.getInstance().getTextureManager().registerProvider(id, new TextureProvider2d() {
			@Override
			public TextureContents prepareState(ResourceManager resources, Identifier location) {
				return new TextureContents(image, new TextureMetadataSection(false, false, MipmapStrategy.AUTO, 0F));
			}
		});
	}
}
