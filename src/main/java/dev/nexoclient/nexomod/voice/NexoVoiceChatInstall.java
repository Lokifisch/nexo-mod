package dev.nexoclient.nexomod.voice;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;


import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;

import dev.nexoclient.nexomod.NexoMod;
import dev.nexoclient.nexomod.store.NexoModInstall;

/**
 * Offers once to download Simple Voice Chat (Max Henkel, All Rights Reserved) from its own
 * Modrinth listing. Nothing of it ships with Nexo. It is loaded into the running game where
 * {@link NexoModInstall} can, otherwise on the next start.
 *
 * <p>ponytail: no updating of the installed copy yet.
 */
public final class NexoVoiceChatInstall {
	private static boolean asked;

	private NexoVoiceChatInstall() {
	}

	public static void register() {
		if (FabricLoader.getInstance().isModLoaded("voicechat") || System.getenv("NEXOMOD_DEV_TOUR") != null) {
			return;
		}
		// From a tick, not screen init: the first-run wizard opens over the title screen and must finish first.
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (!asked && client.gui.screen() instanceof TitleScreen title && client.gui.overlay() == null) {
				asked = true;
				// Dev client only: answers yes, to test the download and live load without clicking.
				if (FabricLoader.getInstance().isDevelopmentEnvironment() && System.getenv("NEXOMOD_DEV_VOICE_YES") != null) {
					download(client);
				} else if (!Files.exists(marker())) {
					ask(client, title);
				}
			}
		});
	}

	private static Path marker() {
		return FabricLoader.getInstance().getConfigDir().resolve("nexomod-voicechat-asked");
	}

	/** Written for a "no" at once, for a "yes" only once the jar is in place. */
	private static void remember() {
		try {
			Files.writeString(marker(), "");
		} catch (IOException e) {
			NexoMod.LOGGER.warn("[nexomod] Voice chat: could not remember the answer.", e);
		}
	}

	private static void ask(Minecraft mc, Screen title) {
		mc.gui.setScreen(new ConfirmScreen(yes -> {
			mc.gui.setScreen(title);
			if (yes) {
				download(mc);
			} else {
				remember();
			}
		}, Component.translatable("nexomod.voice.ask.title"), Component.translatable("nexomod.voice.ask")));
	}

	private static void download(Minecraft mc) {
		NexoModInstall.installOnly(mc, "simple-voice-chat", NexoVoiceChatInstall::remember);
	}
}
