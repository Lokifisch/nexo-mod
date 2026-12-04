package dev.nexoclient.nexomod.util;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import dev.nexoclient.nexomod.util.NexoScreenshotMeta.Info;

/** Run by run.sh. Exits non-zero on the first failed expectation. */
public final class ScreenshotsCheck {
	private static int checks;

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("shots-check");
		Path file = dir.resolve("config").resolve("nexomod-screenshots.json");

		// Normalising: trim, lower-case, dedupe, caps.
		Info i = NexoScreenshotMeta.info("  Base  ", "Build, nether ,BUILD,, wip", "  note ");
		check(i.album().equals("Base"), "album trimmed");
		check(i.tags().equals(List.of("build", "nether", "wip")), "tags distinct lower-case in order: " + i.tags());
		check(i.note().equals("note"), "note trimmed");
		check(NexoScreenshotMeta.info("x".repeat(200), "", "y".repeat(2000)).note().length() == NexoScreenshotMeta.MAX_NOTE_LENGTH, "note capped");
		check(NexoScreenshotMeta.info("", "a,b,c,d,e,f,g,h,i,j,k,l,m,n", "").tags().size() == NexoScreenshotMeta.MAX_TAGS, "tag count capped");
		check(NexoScreenshotMeta.info(null, null, null).isEmpty(), "nulls give empty");

		// Missing file starts empty and does not create one by loading.
		NexoScreenshotMeta m = new NexoScreenshotMeta(file);
		check(m.get("a.png").isEmpty(), "unknown file is empty");
		check(!Files.exists(file), "loading writes nothing");

		// Round trip through disk, and no temp file left behind.
		m.set("2026-11-28_09.00.00.png", i);
		m.set("2026-11-28_10.00.00.png", NexoScreenshotMeta.info("PvP", "funny", ""));
		check(Files.exists(file), "set writes the file");
		check(!Files.exists(file.resolveSibling(file.getFileName() + ".tmp")), "temp file moved away");
		NexoScreenshotMeta again = new NexoScreenshotMeta(file);
		check(again.get("2026-11-28_09.00.00.png").equals(i), "round trip");
		check(again.get("2026-11-28_10.00.00.png").album().equals("PvP"), "second entry round trip");

		// Search: every word, any field, case ignored.
		check(again.matches("2026-11-28_09.00.00.png", "NETHER base"), "match across tag and album");
		check(!again.matches("2026-11-28_09.00.00.png", "nether pvp"), "all words must match");
		check(again.matches("2026-11-28_10.00.00.png", "2026-11-28_10"), "file name matches");
		check(again.matches("anything.png", "   "), "blank query matches");

		// Emptying an entry removes it; remove() drops it.
		again.set("2026-11-28_10.00.00.png", Info.EMPTY);
		check(new NexoScreenshotMeta(file).get("2026-11-28_10.00.00.png").isEmpty(), "empty set removes");
		again.remove("2026-11-28_09.00.00.png");
		check(new NexoScreenshotMeta(file).get("2026-11-28_09.00.00.png").isEmpty(), "remove drops");

		// One malformed entry is dropped, its neighbours kept.
		Files.writeString(file, "{\"version\":1,\"shots\":{\"good.png\":{\"album\":\"A\",\"tags\":[\"t\"],\"note\":\"n\"},"
				+ "\"bad.png\":\"oops\",\"bad2.png\":{\"tags\":5}}}");
		NexoScreenshotMeta partial = new NexoScreenshotMeta(file);
		check(partial.get("good.png").album().equals("A"), "good entry kept");
		check(partial.get("bad.png").isEmpty() && partial.get("bad2.png").isEmpty(), "bad entries dropped");
		check(!Files.exists(file.resolveSibling(file.getFileName() + ".bad")), "partly bad file is not moved aside");

		// Not JSON at all: moved to .bad, then usable again.
		Files.writeString(file, "this is not json {{{");
		NexoScreenshotMeta junk = new NexoScreenshotMeta(file);
		check(junk.get("good.png").isEmpty(), "junk file loads empty");
		check(Files.exists(file.resolveSibling(file.getFileName() + ".bad")), "junk file kept as .bad");
		check(!Files.exists(file), "junk file moved away");
		junk.set("n.png", NexoScreenshotMeta.info("", "x", ""));
		check(new NexoScreenshotMeta(file).get("n.png").tags().equals(List.of("x")), "usable after recovery");

		// Valid JSON of the wrong shape (an array) is also kept as .bad.
		Files.writeString(file, "[1,2,3]");
		new NexoScreenshotMeta(file);
		check(!Files.exists(file), "wrong-shape file moved away");

		// A path that cannot be read as a file (a directory) switches saving off instead of throwing.
		Path asDir = dir.resolve("config").resolve("dirnotes.json");
		Files.createDirectories(asDir);
		NexoScreenshotMeta unreadable = new NexoScreenshotMeta(asDir);
		unreadable.set("q.png", NexoScreenshotMeta.info("a", "", ""));
		check(Files.isDirectory(asDir), "unreadable path left alone");

		System.out.println("screenshots-check: " + checks + " checks passed");
	}

	private static void check(boolean ok, String what) {
		checks++;
		if (!ok) {
			System.err.println("FAIL: " + what);
			System.exit(1);
		}
	}
}
