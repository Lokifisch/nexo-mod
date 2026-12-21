package dev.nexoclient.nexomod.util;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.network.chat.Component;

import dev.nexoclient.nexomod.screen.NexoConfig;

/**
 * Keybind that takes a vanilla screenshot (saved as usual) and also puts the
 * image on the system clipboard. Java has no usable image clipboard inside
 * Minecraft's headless AWT, so the clipboard is filled by a fixed external
 * tool; the PNG path travels via stdin / an environment variable, never in
 * command text.
 */
public final class NexoScreenshotCopy {
	private static KeyMapping key;

	private NexoScreenshotCopy() {
	}

	/** Unbound by default. */
	public static void register() {
		key = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.nexomod.screenshotCopy",
				dev.nexoclient.nexomod.compat.NexoCompat.KEYBOARD, InputConstants.UNKNOWN.getValue(), KeyMapping.Category.MISC));
		ClientTickEvents.END_CLIENT_TICK.register(NexoScreenshotCopy::tick);
	}

	private static void tick(Minecraft client) {
		if (key == null) {
			return;
		}
		while (key.consumeClick()) {
			if (!NexoConfig.get().screenshotCopyEnabled() || client.level == null) {
				continue;
			}
			Screenshot.grab(client.gameDirectory, client.gameRenderer.mainRenderTarget(),
					message -> client.execute(() -> client.gui.hud.getChat().addClientSystemMessage(message)));
			Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget(), image -> {
				Path tmp = null;
				try {
					tmp = Files.createTempFile("nexo-shot", ".png");
					image.writeToFile(tmp);
				} catch (IOException e) {
					if (tmp != null) {
						try {
							Files.deleteIfExists(tmp);
						} catch (IOException ignored) {
							// best effort
						}
					}
					tmp = null;
					say(client, "Screenshot copy failed: " + e.getMessage());
				} finally {
					image.close();
				}
				if (tmp != null) {
					Path file = tmp;
					Thread t = new Thread(() -> copy(file, text -> say(client, text)), "nexo-screenshot-copy");
					t.setDaemon(true);
					t.start();
				}
			});
		}
	}

	/**
	 * Puts a screenshot already on disk on the clipboard, for the screenshot manager. Works on a
	 * temporary copy, because {@link #copy} deletes the file it is given; the original is never
	 * touched. The file copy and the clipboard tool both run on a worker thread, never the caller's;
	 * {@code report} gets one line of outcome there.
	 */
	public static void copyFile(Path source, java.util.function.Consumer<String> report) {
		Thread t = new Thread(() -> {
			Path tmp = null;
			try {
				tmp = Files.createTempFile("nexo-shot", ".png");
				Files.copy(source, tmp, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			} catch (IOException e) {
				if (tmp != null) {
					try {
						Files.deleteIfExists(tmp);
					} catch (IOException ignored) {
						// best effort
					}
				}
				report.accept("Screenshot copy failed: " + e.getMessage());
				return;
			}
			copy(tmp, report);
		}, "nexo-screenshot-copy");
		t.setDaemon(true);
		t.start();
	}

	private static void copy(Path png, java.util.function.Consumer<String> report) {
		try {
			String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
			ProcessBuilder pb;
			if (os.contains("win")) {
				// Absolute: Windows searches the working directory (the game
				// folder) before PATH, so a bare name could run a planted copy.
				String powershell = System.getenv().getOrDefault("SystemRoot", "C:\\Windows")
						+ "\\System32\\WindowsPowerShell\\v1.0\\powershell.exe";
				pb = new ProcessBuilder(powershell, "-NoProfile", "-STA", "-Command",
						"Add-Type -AssemblyName System.Windows.Forms,System.Drawing;"
								+ "[Windows.Forms.Clipboard]::SetImage([Drawing.Image]::FromFile($env:NEXO_IMG))");
			} else if (os.contains("mac")) {
				pb = new ProcessBuilder("osascript", "-e",
						"set the clipboard to (read (POSIX file (system attribute \"NEXO_IMG\")) as «class PNGf»)");
			} else if (System.getenv("WAYLAND_DISPLAY") != null) {
				pb = new ProcessBuilder(List.of("wl-copy", "--type", "image/png"));
				pb.redirectInput(png.toFile());
			} else {
				pb = new ProcessBuilder(List.of("xclip", "-selection", "clipboard", "-t", "image/png", "-i"));
				pb.redirectInput(png.toFile());
			}
			pb.environment().put("NEXO_IMG", png.toString());
			pb.redirectErrorStream(true);
			pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
			Process p = pb.start();
			// wl-copy/xclip fork a server that outlives the call; they return once
			// the clipboard is claimed. A hang means something is wrong.
			if (!p.waitFor(10, TimeUnit.SECONDS)) {
				p.destroyForcibly();
				report.accept("Screenshot copy failed: clipboard tool timed out");
			} else if (p.exitValue() != 0) {
				report.accept("Screenshot copy failed: clipboard tool exited " + p.exitValue());
			} else {
				report.accept("Screenshot copied");
			}
		} catch (IOException e) {
			report.accept("Screenshot copy failed: " + e.getMessage() + " (is wl-copy / xclip installed?)");
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} finally {
			// ponytail: xclip serves the image from the file's bytes it already read; deleting is safe.
			try {
				Files.deleteIfExists(png);
			} catch (IOException ignored) {
			}
		}
	}

	private static void say(Minecraft client, String text) {
		client.execute(() -> client.gui.hud.getChat().addClientSystemMessage(Component.literal(text)));
	}
}
