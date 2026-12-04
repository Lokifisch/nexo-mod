package dev.nexoclient.nexomod.hud;

import java.util.Locale;

/**
 * How the stat lines write their numbers. Imports nothing but {@code java.util.Locale}
 * so {@code tools/stats-check} can run it with plain {@code javac}.
 *
 * <p>Locale is pinned to {@link Locale#ROOT} on purpose: a HUD line that changed its
 * digit grouping with the OS language would read as a different number.
 */
public final class NexoStatsFormat {
	private NexoStatsFormat() {
	}

	/** A running clock: {@code 4:07}, or {@code 1:02:09} once past the hour. Negative reads as zero. */
	public static String clock(long millis) {
		long total = Math.max(0, millis / 1000);
		long hours = total / 3600;
		long minutes = (total % 3600) / 60;
		long seconds = total % 60;
		return hours > 0
				? String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
				: String.format(Locale.ROOT, "%d:%02d", minutes, seconds);
	}

	/**
	 * A lifetime duration, coarse on purpose (seconds mean nothing over weeks):
	 * {@code 0m}, {@code 45m}, {@code 3h 05m}, {@code 12d 4h}.
	 */
	public static String playTime(long seconds) {
		long total = Math.max(0, seconds);
		long days = total / 86_400;
		long hours = (total % 86_400) / 3600;
		long minutes = (total % 3600) / 60;
		if (days > 0) {
			return days + "d " + hours + "h";
		}
		if (hours > 0) {
			return String.format(Locale.ROOT, "%dh %02dm", hours, minutes);
		}
		return minutes + "m";
	}

	/** {@code 12,345}. */
	public static String count(long value) {
		return String.format(Locale.ROOT, "%,d", Math.max(0, value));
	}

	/** Mean length of a session; {@code --} before there is one to average. */
	public static String averageSession(long playSeconds, long sessions) {
		return sessions <= 0 ? "--" : playTime(playSeconds / sessions);
	}

	/** {@code a + b}, stopping at {@link Long#MAX_VALUE} rather than wrapping negative. */
	public static long addSaturating(long a, long b) {
		long sum = a + b;
		return ((a ^ sum) & (b ^ sum)) < 0 ? (a < 0 ? Long.MIN_VALUE : Long.MAX_VALUE) : sum;
	}
}
