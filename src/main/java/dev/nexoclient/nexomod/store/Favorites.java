package dev.nexoclient.nexomod.store;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import net.fabricmc.loader.api.FabricLoader;

import dev.nexoclient.nexomod.NexoMod;

/** The mods the player starred, one id a line. */
final class Favorites {
	private static Set<String> ids;

	private Favorites() {
	}

	private static Path file() {
		return FabricLoader.getInstance().getConfigDir().resolve("nexomod-favorite-mods.txt");
	}

	static Set<String> ids() {
		if (ids == null) {
			ids = new HashSet<>();
			try {
				ids.addAll(Files.readAllLines(file()));
			} catch (NoSuchFileException none) {
				// Nothing starred yet.
			} catch (IOException e) {
				NexoMod.LOGGER.warn("[nexomod] Could not read the favourite mods.", e);
			}
		}
		return ids;
	}

	static void toggle(String id) {
		if (!ids().remove(id)) ids.add(id);
		try {
			Files.write(file(), ids.stream().sorted().toList());
		} catch (IOException e) {
			NexoMod.LOGGER.warn("[nexomod] Could not save the favourite mods.", e);
		}
	}
}
