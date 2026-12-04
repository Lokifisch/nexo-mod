package dev.nexoclient.nexomod.voice;

import de.maxhenkel.voicechat.api.VoicechatApi;
import de.maxhenkel.voicechat.api.VoicechatPlugin;

import dev.nexoclient.nexomod.NexoMod;

/** Nexo's hook into Simple Voice Chat. Only Simple Voice Chat loads this class. */
public final class NexoVoicePlugin implements VoicechatPlugin {
	private static volatile VoicechatApi api;

	/** Null until Simple Voice Chat is running. */
	public static VoicechatApi api() {
		return api;
	}

	@Override
	public String getPluginId() {
		return NexoMod.MOD_ID;
	}

	@Override
	public void initialize(VoicechatApi voicechat) {
		api = voicechat;
		NexoMod.LOGGER.info("[nexomod] Voice chat: hooked.");
	}
}
