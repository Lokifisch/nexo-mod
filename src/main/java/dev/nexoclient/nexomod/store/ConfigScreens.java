package dev.nexoclient.nexomod.store;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.EntrypointContainer;
import net.minecraft.client.gui.screens.Screen;

import dev.nexoclient.nexomod.NexoMod;

/**
 * The config screens mods offer through Mod Menu's {@code modmenu} entrypoint. Reflection only,
 * so Mod Menu is not needed to build or to run; without it there are no such screens to find.
 */
final class ConfigScreens {
	private ConfigScreens() {
	}

	/** By mod id: given the screen to return to, the mod's config screen or null. */
	static Map<String, Function<Screen, Screen>> find() {
		Map<String, Function<Screen, Screen>> found = new HashMap<>();
		Class<?> api;
		Class<?> factory;
		try {
			ClassLoader loader = ConfigScreens.class.getClassLoader();
			api = Class.forName("com.terraformersmc.modmenu.api.ModMenuApi", false, loader);
			factory = Class.forName("com.terraformersmc.modmenu.api.ConfigScreenFactory", false, loader);
		} catch (ClassNotFoundException absent) {
			return found;
		}
		Map<String, Function<Screen, Screen>> provided = new HashMap<>();
		// One at a time, so a broken mod costs only its own button.
		for (EntrypointContainer<Object> container : FabricLoader.getInstance().getEntrypointContainers("modmenu", Object.class)) {
			String id = container.getProvider().getMetadata().getId();
			try {
				Object entry = container.getEntrypoint();
				Object own = api.getMethod("getModConfigScreenFactory").invoke(entry);
				if (own != null) found.put(id, opener(factory, own, id));
				Map<?, ?> others = (Map<?, ?>) api.getMethod("getProvidedConfigScreenFactories").invoke(entry);
				others.forEach((other, theirs) -> provided.put((String) other, opener(factory, theirs, (String) other)));
			} catch (Exception | LinkageError e) {
				NexoMod.LOGGER.debug("[nexomod] No config screen from {}.", id, e);
			}
		}
		provided.forEach(found::putIfAbsent);
		// Every entry returns a factory, many the default that makes nothing; the caller drops those.
		return found;
	}

	private static Function<Screen, Screen> opener(Class<?> factory, Object target, String id) {
		return parent -> {
			try {
				return (Screen) factory.getMethod("create", Screen.class).invoke(target, parent);
			} catch (Exception | LinkageError e) {
				NexoMod.LOGGER.warn("[nexomod] The config screen of {} failed.", id, e);
				return null;
			}
		};
	}
}
