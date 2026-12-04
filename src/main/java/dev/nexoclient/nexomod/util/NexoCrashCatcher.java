package dev.nexoclient.nexomod.util;

import net.minecraft.CrashReport;
import net.minecraft.ReportedException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.AlertScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;

import dev.nexoclient.nexomod.NexoMod;

/**
 * After a crash in the game loop: saves the usual crash report, leaves the world and shows a
 * screen. The idea of Not Enough Crashes, written here from scratch.
 *
 * <p>Gives up, so vanilla crashes as it normally would, when the JVM itself is failing or when
 * crashes keep coming.
 *
 * <p>ponytail: resets no renderer or mod state beyond leaving the world, and does not cover
 * crashes during startup.
 */
public final class NexoCrashCatcher {
	private static final int LIMIT = 3;
	private static final long WINDOW_NANOS = 60_000_000_000L;
	private static final long[] recent = new long[LIMIT];
	private static int count;

	private NexoCrashCatcher() {
	}

	public static void handle(Minecraft client, Throwable crash) {
		// Vanilla has its own handling for running out of memory.
		if (crash instanceof VirtualMachineError && !(crash instanceof StackOverflowError)) {
			sneaky(crash);
		}
		long now = System.nanoTime();
		long oldest = recent[count % LIMIT];
		if (count >= LIMIT && now - oldest < WINDOW_NANOS) {
			sneaky(crash);
		}
		recent[count++ % LIMIT] = now;
		try {
			CrashReport report = crash instanceof ReportedException reported
					? reported.getReport() : new CrashReport("Unexpected error", crash);
			client.fillReport(report);
			NexoMod.LOGGER.error("[nexomod] Caught a crash.", crash);
			Minecraft.saveReport(client.gameDirectory, report);
			AlertScreen screen = new AlertScreen(() -> client.gui.setScreen(new TitleScreen()),
					Component.translatable("nexomod.crash.title"),
					// The type only: a message can carry an address, a user path or coordinates onto a stream.
					Component.translatable("nexomod.crash.body", report.getException().getClass().getSimpleName()));
			if (client.level != null) {
				client.disconnect(screen, false);
			} else {
				client.gui.setScreen(screen);
			}
		} catch (Throwable failed) {
			// The original crash is the one worth reporting.
			crash.addSuppressed(failed);
			sneaky(crash);
		}
	}

	@SuppressWarnings("unchecked")
	private static <T extends Throwable> void sneaky(Throwable crash) throws T {
		throw (T) crash;
	}
}
