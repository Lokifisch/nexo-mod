package dev.nexoclient.nexomod.hud;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import dev.nexoclient.nexomod.hud.NexoLifetimeStats.Totals;

/**
 * Asserts {@link NexoStatsFormat} against hand-worked strings and
 * {@link NexoLifetimeStats} against a scratch directory.
 *
 * <p>The numbers are worth pinning because every mistake is quiet: a play-time line that
 * rolls 59m into "0h 59m" or drops a day reads as a plausible number. The store is worth
 * pinning because its failure is losing someone's totals, which nothing would report.
 * Same house style as {@code tools/armorbar-check}: a checked-in main class, no framework.
 * Run through {@code tools/stats-check/run.sh}.
 */
public final class StatsCheck {
	private static final List<String> FAILURES = new ArrayList<>();

	public static void main(String[] args) throws IOException {
		formatting();
		saturatingAdd();
		roundTripAcrossRestarts();
		accountsStaySeparate();
		corruptFileIsKeptAndReplaced();
		badEntriesAreSkippedOrClamped();
		noTempFileLeftBehind();
		migrationTakesTheLargerAndRemovesTheOldFile();

		if (!FAILURES.isEmpty()) {
			FAILURES.forEach(failure -> System.out.println("FAIL: " + failure));
			System.out.println(FAILURES.size() + " check(s) failed");
			System.exit(1);
		}
		System.out.println("OK: stat formatting and the lifetime store match every hand-worked case.");
	}

	private static void formatting() {
		expect("clock 0", NexoStatsFormat.clock(0), "0:00");
		expect("clock 4:07", NexoStatsFormat.clock(247_000), "4:07");
		expect("clock rounds down", NexoStatsFormat.clock(59_999), "0:59");
		expect("clock 1:02:09", NexoStatsFormat.clock(3_729_000), "1:02:09");
		expect("clock negative is zero", NexoStatsFormat.clock(-5_000), "0:00");

		expect("playTime zero", NexoStatsFormat.playTime(0), "0m");
		expect("playTime 59s", NexoStatsFormat.playTime(59), "0m");
		expect("playTime 45m", NexoStatsFormat.playTime(45 * 60), "45m");
		expect("playTime 59m59s does not become 1h", NexoStatsFormat.playTime(3599), "59m");
		expect("playTime 1h exactly", NexoStatsFormat.playTime(3600), "1h 00m");
		expect("playTime 3h05m", NexoStatsFormat.playTime(3 * 3600 + 5 * 60), "3h 05m");
		expect("playTime 23h59m", NexoStatsFormat.playTime(86_399), "23h 59m");
		expect("playTime exactly a day", NexoStatsFormat.playTime(86_400), "1d 0h");
		expect("playTime 12d4h", NexoStatsFormat.playTime(12 * 86_400L + 4 * 3600 + 59 * 60), "12d 4h");
		expect("playTime negative", NexoStatsFormat.playTime(-1), "0m");

		expect("count small", NexoStatsFormat.count(7), "7");
		expect("count 999", NexoStatsFormat.count(999), "999");
		expect("count 1000", NexoStatsFormat.count(1000), "1,000");
		expect("count 1234567", NexoStatsFormat.count(1_234_567), "1,234,567");
		expect("count negative", NexoStatsFormat.count(-3), "0");

		expect("average with no sessions", NexoStatsFormat.averageSession(500, 0), "--");
		expect("average 3 sessions of 20m", NexoStatsFormat.averageSession(3 * 20 * 60, 3), "20m");
		expect("average truncates", NexoStatsFormat.averageSession(7200 + 59, 2), "1h 00m");
	}

	private static void saturatingAdd() {
		expect("add", NexoStatsFormat.addSaturating(2, 3), 5L);
		expect("add stops at max", NexoStatsFormat.addSaturating(Long.MAX_VALUE, 1), Long.MAX_VALUE);
		expect("add stops at max (both large)", NexoStatsFormat.addSaturating(Long.MAX_VALUE - 1, Long.MAX_VALUE - 1), Long.MAX_VALUE);
		Totals huge = new Totals(Long.MAX_VALUE, 0, 0, 0).plus(new Totals(5, 1, 2, 3));
		expect("Totals.plus saturates play time", huge.playSeconds(), Long.MAX_VALUE);
		expect("Totals.plus still adds the rest", huge.sessions() + huge.deaths() + huge.blocks(), 6L);
		expect("Totals clamps negatives", new Totals(-1, -2, -3, -4), Totals.ZERO);
	}

	private static void roundTripAcrossRestarts() throws IOException {
		Path dir = Files.createTempDirectory("stats-check");
		Path file = dir.resolve("stats.json");
		NexoLifetimeStats first = new NexoLifetimeStats(file);
		expect("unknown account is zero", first.totals("a"), Totals.ZERO);
		first.add("a", new Totals(3600, 1, 2, 500));
		first.add("a", new Totals(60, 0, 1, 10));
		expect("running total", first.totals("a"), new Totals(3660, 1, 3, 510));

		NexoLifetimeStats second = new NexoLifetimeStats(file);
		expect("totals survive a restart", second.totals("a"), new Totals(3660, 1, 3, 510));
		second.add("a", new Totals(10, 1, 0, 0));
		expect("a second run adds on top", new NexoLifetimeStats(file).totals("a"), new Totals(3670, 2, 3, 510));
	}

	private static void accountsStaySeparate() throws IOException {
		Path file = Files.createTempDirectory("stats-check").resolve("stats.json");
		NexoLifetimeStats stats = new NexoLifetimeStats(file);
		stats.add("a", new Totals(1, 1, 1, 1));
		stats.add("b", new Totals(20, 2, 2, 2));
		NexoLifetimeStats reloaded = new NexoLifetimeStats(file);
		expect("account a", reloaded.totals("a"), new Totals(1, 1, 1, 1));
		expect("account b", reloaded.totals("b"), new Totals(20, 2, 2, 2));
	}

	private static void corruptFileIsKeptAndReplaced() throws IOException {
		Path dir = Files.createTempDirectory("stats-check");
		Path file = dir.resolve("stats.json");
		for (String garbage : new String[] {"", "not json {{{", "[1,2,3]", "{}", "{\"accounts\": 7}", "\"text\""}) {
			Files.writeString(file, garbage, StandardCharsets.UTF_8);
			Files.deleteIfExists(dir.resolve("stats.json.bad"));
			NexoLifetimeStats stats = new NexoLifetimeStats(file);
			expect("garbage starts empty: " + garbage, stats.totals("a"), Totals.ZERO);
			// "" parses as no JSON at all (null), which must not be a crash either.
			stats.add("a", new Totals(5, 1, 0, 0));
			expect("garbage then usable: " + garbage, new NexoLifetimeStats(file).totals("a"), new Totals(5, 1, 0, 0));
			if (!garbage.isEmpty() && !Files.exists(dir.resolve("stats.json.bad"))) {
				FAILURES.add("the unreadable file was not kept as .bad: " + garbage);
			}
		}
	}

	private static void badEntriesAreSkippedOrClamped() throws IOException {
		Path file = Files.createTempDirectory("stats-check").resolve("stats.json");
		Files.writeString(file, """
				{"version":1,"accounts":{
				  "good":{"playSeconds":100,"sessions":2,"deaths":3,"blocks":4},
				  "negative":{"playSeconds":-100,"sessions":2,"deaths":-3,"blocks":4},
				  "partial":{"playSeconds":50},
				  "wrongType":{"playSeconds":"soon","sessions":{"x":1},"deaths":[1,2],"blocks":9},
				  "notAnObject":12
				}}""", StandardCharsets.UTF_8);
		NexoLifetimeStats stats = new NexoLifetimeStats(file);
		expect("good entry kept", stats.totals("good"), new Totals(100, 2, 3, 4));
		expect("negative clamped", stats.totals("negative"), new Totals(0, 2, 0, 4));
		expect("missing fields are zero", stats.totals("partial"), new Totals(50, 0, 0, 0));
		expect("wrong types are zero, the rest kept", stats.totals("wrongType"), new Totals(0, 0, 0, 9));
		expect("non-object entry dropped", stats.totals("notAnObject"), Totals.ZERO);
	}

	private static void noTempFileLeftBehind() throws IOException {
		Path dir = Files.createTempDirectory("stats-check");
		Path file = dir.resolve("nested").resolve("stats.json");
		new NexoLifetimeStats(file).add("a", new Totals(1, 1, 1, 1));
		try (var entries = Files.list(file.getParent())) {
			List<String> names = entries.map(p -> p.getFileName().toString()).toList();
			expect("only the stats file remains (parent directory created on demand)", names, List.of("stats.json"));
		}
	}

	private static void migrationTakesTheLargerAndRemovesTheOldFile() throws IOException {
		Path dir = Files.createTempDirectory("stats-check");
		Path legacy = dir.resolve("config").resolve("old.json");
		Path shared = dir.resolve("shared").resolve("new.json");
		new NexoLifetimeStats(legacy).add("a", new Totals(100, 5, 1, 900));
		new NexoLifetimeStats(legacy).add("onlyOld", new Totals(7, 1, 0, 0));
		new NexoLifetimeStats(shared).add("a", new Totals(300, 2, 4, 50));

		NexoLifetimeStats stats = new NexoLifetimeStats(shared);
		stats.migrateFrom(legacy);
		expect("larger value per field", stats.totals("a"), new Totals(300, 5, 4, 900));
		expect("account only in the old file is kept", stats.totals("onlyOld"), new Totals(7, 1, 0, 0));
		expect("written to the shared file", new NexoLifetimeStats(shared).totals("a"), new Totals(300, 5, 4, 900));
		if (Files.exists(legacy)) {
			FAILURES.add("the old file was not deleted after migrating");
		}
		stats.migrateFrom(legacy);
		expect("a second migrate is a no-op", stats.totals("a"), new Totals(300, 5, 4, 900));

		// A corrupt old file must not break the shared one.
		Files.createDirectories(legacy.getParent());
		Files.writeString(legacy, "garbage{", StandardCharsets.UTF_8);
		stats.migrateFrom(legacy);
		expect("corrupt old file leaves totals alone", stats.totals("a"), new Totals(300, 5, 4, 900));
	}


	// -- helpers ---------------------------------------------------------------

	private static void expect(String what, Object actual, Object wanted) {
		if (!Objects.equals(actual, wanted)) {
			FAILURES.add(what + " was " + actual + ", expected " + wanted);
		}
	}

	private StatsCheck() {
	}
}
