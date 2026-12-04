package dev.nexoclient.nexomod.store;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.network.chat.Component;

import dev.nexoclient.nexomod.NexoMod;
import dev.nexoclient.nexomod.hotload.HotLoader;

/** Download from Modrinth, then run it now where {@link HotLoader} can; otherwise on the next start. */
public final class NexoModInstall {
	private static final Executor WORKER = task -> Thread.ofVirtual().name("nexo-mod-install").start(task);
	/** One at a time: installs share the mods folder and the loader. */
	private static CompletableFuture<Void> queue = CompletableFuture.completedFuture(null);

	private NexoModInstall() {
	}

	/**
	 * For a prompt that named only this project, so it is refused if it would bring others.
	 * Only after the player said yes.
	 */
	public static void installOnly(Minecraft mc, String project, Runnable downloaded) {
		CompletableFuture.supplyAsync(() -> {
			try {
				List<Modrinth.Item> items = Modrinth.plan(project);
				if (items.size() != 1) throw new IllegalStateException("needs other mods; install it from the mod store");
				return items;
			} catch (Exception e) {
				throw new CompletionException(e);
			}
		}, WORKER).whenComplete((items, error) -> {
			if (error != null) {
				failed(mc, project, error);
			} else {
				install(mc, items, downloaded);
			}
		});
	}

	/** Only after the player saw the list and said yes. {@code downloaded} runs once the files are in place. */
	static synchronized void install(Minecraft mc, List<Modrinth.Item> items, Runnable downloaded) {
		queue = queue.thenCompose(previous -> CompletableFuture.supplyAsync(() -> {
			try {
				return Modrinth.install(items, Installed.folder());
			} catch (Exception e) {
				throw new CompletionException(e);
			}
		}, WORKER)).thenCompose(jars -> {
			downloaded.run();
			if (jars.isEmpty()) {
				return CompletableFuture.completedFuture(null);
			}
			CompletableFuture<Void> all = CompletableFuture.completedFuture(null);
			for (Modrinth.Jar jar : jars) {
				all = all.thenCompose(done -> HotLoader.load(jar.path(), jar.sha512()));
			}
			return report(mc, all);
		}).exceptionally(error -> {
			failed(mc, items.toString(), error);
			return null;
		});
	}

	/** Jars the player picked and confirmed. {@code done} gets null, or why nothing was added. */
	static synchronized void addFiles(Minecraft mc, List<Modrinth.Local> picked, java.util.function.Consumer<String> done) {
		queue = queue.thenCompose(previous -> CompletableFuture.supplyAsync(() -> {
			try {
				return Modrinth.place(picked, Installed.folder());
			} catch (Exception e) {
				throw new CompletionException(e);
			}
		}, WORKER).thenCompose(jars -> {
			done.accept(null);
			CompletableFuture<Void> all = CompletableFuture.completedFuture(null);
			for (Modrinth.Jar jar : jars) {
				all = all.thenCompose(ok -> HotLoader.load(jar.path(), jar.sha512()));
			}
			return report(mc, all);
		}).exceptionally(error -> {
			NexoMod.LOGGER.warn("[nexomod] Could not add the files.", error);
			Throwable cause = error.getCause() != null ? error.getCause() : error;
			done.accept(String.valueOf(cause.getMessage()));
			return null;
		}));
	}

	/** A mod the player just switched back on. */
	static synchronized void loadExisting(Minecraft mc, Path jar, String sha512) {
		queue = queue.thenCompose(previous -> report(mc, HotLoader.load(jar, sha512)));
	}

	private static CompletableFuture<Void> report(Minecraft mc, CompletableFuture<Void> loading) {
		return loading.handle((ok, error) -> {
			if (error != null) {
				NexoMod.LOGGER.warn("[nexomod] Could not load live.", error);
			}
			// The loader's own refusals say why; anything else is only in the log.
			Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
			String why = cause instanceof UnsupportedOperationException ? cause.getMessage() : null;
			toast(mc, HotLoader.dirty() ? "nexomod.store.dirty" : error == null ? "nexomod.store.live" : "nexomod.store.later", why);
			return null;
		});
	}

	private static void failed(Minecraft mc, String what, Throwable error) {
		NexoMod.LOGGER.warn("[nexomod] Install of {} failed.", what, error);
		toast(mc, "nexomod.store.failed", null);
	}

	private static void toast(Minecraft mc, String key, String why) {
		// A toast, not a screen: the player may be joining a server by now.
		mc.execute(() -> SystemToast.addOrUpdate(mc.gui.toastManager(), SystemToast.SystemToastId.PERIODIC_NOTIFICATION,
				Component.translatable(key + ".title"),
				why == null ? Component.translatable(key) : Component.translatable(key).append(" (" + why + ")")));
	}
}
