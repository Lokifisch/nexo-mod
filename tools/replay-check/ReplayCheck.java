package dev.nexoclient.nexomod.replay;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.imageio.ImageIO;

/**
 * Runs the replay encode command against a real ffmpeg: 30 JPEG frames of an
 * odd size (853x479, as real windows often are) piped in as the mod pipes them,
 * then the MP4 is inspected. Catches a wrong flag, an odd-dimension refusal and
 * a lost frame rate, none of which show until a player presses Save Replay.
 * Needs ffmpeg on the PATH.
 */
public final class ReplayCheck {
	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("nexo-replay-check");
		Path out = dir.resolve("out.mp4");
		try {
			Process p = new ProcessBuilder(NexoReplayCommand.encode("ffmpeg", 10, out.toString()))
					.redirectErrorStream(true).redirectOutput(dir.resolve("encode.log").toFile()).start();
			try (OutputStream in = p.getOutputStream()) {
				for (int i = 0; i < 30; i++) {
					BufferedImage frame = new BufferedImage(853, 479, BufferedImage.TYPE_INT_RGB);
					Graphics2D g = frame.createGraphics();
					g.setColor(new Color(i * 8, 90, 255 - i * 8));
					g.fillRect(0, 0, 853, 479);
					g.setColor(Color.WHITE);
					g.fillRect(10 + i * 20, 200, 40, 40);
					g.dispose();
					ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
					ImageIO.write(frame, "jpg", jpeg);
					in.write(jpeg.toByteArray());
				}
			}
			int exit = p.waitFor();
			check(exit == 0, "ffmpeg exits 0 (log: " + Files.readString(dir.resolve("encode.log")).strip() + ")");
			check(Files.size(out) > 1000, "an MP4 was written");

			Process probe = new ProcessBuilder("ffmpeg", "-hide_banner", "-i", out.toString()).redirectErrorStream(true).start();
			String info = new String(probe.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
			probe.waitFor();
			check(info.contains("Video: h264"), "video is H.264");
			check(info.contains("852x478"), "odd 853x479 was rounded down to an even 852x478");
			check(info.contains("yuv420p(tv") && !info.contains("yuvj"), "pixel format is yuv420p in TV range, not yuvj420p; ffmpeg said: " + info.lines().filter(l -> l.contains("Video:")).findFirst().orElse("?"));
			check(info.contains("SAR 1:1"), "pixel aspect ratio is square");
			check(info.contains("Duration: 00:00:03"), "30 frames at 10 fps last 3 seconds");
		} finally {
			try (var files = Files.list(dir)) {
				files.forEach(f -> f.toFile().delete());
			}
			dir.toFile().delete();
		}
		System.out.println("all passed");
	}

	private static void check(boolean ok, String what) {
		System.out.println((ok ? "ok   " : "FAIL ") + what);
		if (!ok) {
			System.exit(1);
		}
	}
}
