package dev.nexoclient.nexomod.replay;

import java.util.List;

/**
 * The ffmpeg command line that turns the replay buffer's JPEG frames into an
 * MP4. No Minecraft imports on purpose, so {@code tools/replay-check} can run
 * it against a real ffmpeg: a wrong flag here fails at save time, long after the
 * footage you wanted is gone.
 *
 * <p>Frames arrive on stdin as a stream of JPEGs ({@code image2pipe}). The scale
 * filter rounds both sides down to an even number because H.264 in
 * {@code yuv420p} refuses odd dimensions, and window sizes are often odd. JPEG is
 * full-range, so it is converted to the TV range every player expects (left alone
 * it is labelled {@code yuvj420p}, which some players show washed out), and the
 * rounding is stopped from leaving a skewed pixel aspect ratio.
 */
public final class NexoReplayCommand {
	private NexoReplayCommand() {
	}

	public static List<String> encode(String ffmpeg, int fps, String output) {
		return List.of(ffmpeg, "-hide_banner", "-loglevel", "error", "-y",
				"-f", "image2pipe", "-framerate", Integer.toString(fps), "-c:v", "mjpeg", "-i", "-",
				"-vf", "scale=trunc(iw/2)*2:trunc(ih/2)*2:in_range=pc:out_range=tv,setsar=1,format=yuv420p",
				"-c:v", "libx264", "-preset", "veryfast", "-crf", "23", "-pix_fmt", "yuv420p",
				"-movflags", "+faststart", output);
	}
}
