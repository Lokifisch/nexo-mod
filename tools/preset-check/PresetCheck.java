package dev.nexoclient.nexomod.screen;

import java.util.Arrays;

/** Run by run.sh. Exits non-zero on the first failed expectation. */
public final class PresetCheck {
	private static int checks;

	public static void main(String[] args) {
		table(NexoPresets.CROSSHAIR, 7, new int[] {4, 0xFFFFFF, 20, 6, 20, 1, 1}, "crosshair");
		table(NexoPresets.ARMOR_HUD, 5, new int[] {1, 1, 1, 2, 100}, "armorHud");

		// Ranges the real setters allow (NexoConfig.setCrosshairSize clamps 1..20, thickness 1..6).
		for (int[] row : NexoPresets.CROSSHAIR.rows()) {
			check(row[0] >= 0 && row[0] <= 3, "crosshair shape ordinal in enum range");
			check(row[2] >= 1 && row[2] <= 20, "crosshair size in 1..20");
			check(row[3] >= 1 && row[3] <= 6, "crosshair thickness in 1..6");
			check(row[5] <= 1 && row[6] <= 1, "crosshair flags are 0/1");
		}
		for (int[] row : NexoPresets.ARMOR_HUD.rows()) {
			check(row[0] >= 0 && row[0] <= 1, "orientation ordinal in enum range");
			check(row[1] <= 1 && row[2] <= 1, "armor flags are 0/1");
			check(row[3] >= 0 && row[3] <= 2, "durability mode ordinal in enum range");
			check(row[4] >= 0 && row[4] <= 100, "warn percent in 0..100");
		}

		// next(): Custom goes to the first, the last wraps.
		check(NexoPresets.CROSSHAIR.next(-1) == 0, "next from Custom is the first");
		check(NexoPresets.CROSSHAIR.next(NexoPresets.CROSSHAIR.size() - 1) == 0, "next wraps");
		check(NexoPresets.ARMOR_HUD.next(0) == 1, "next steps");

		// knobs() hands out a copy: editing it must not change the table.
		int[] copy = NexoPresets.ARMOR_HUD.knobs(0);
		copy[0] = 99;
		check(NexoPresets.ARMOR_HUD.knobs(0)[0] != 99, "knobs() is a copy");

		// The wizard's rule: who is asked once.
		check(!NexoSetupLogic.setupDone(false, false, null), "no config file: fresh install, asked");
		check(NexoSetupLogic.setupDone(true, false, null), "file without the flag: existing install, not asked");
		check(NexoSetupLogic.setupDone(true, false, "true"), "flag true: done");
		check(!NexoSetupLogic.setupDone(true, false, "false"), "flag false: still to ask");
		check(NexoSetupLogic.setupDone(true, false, " TRUE "), "flag is trimmed and case-insensitive");
		check(NexoSetupLogic.setupDone(true, true, null), "unreadable file: done");
		check(NexoSetupLogic.setupDone(true, true, "false"), "unreadable file wins over a flag");
		check(NexoSetupLogic.setupDone(false, true, null), "read failure always means done");

		System.out.println("preset-check: " + checks + " checks passed");
	}

	private static void table(NexoPresets.Table t, int arity, int[] custom, String name) {
		check(t.size() >= 2, name + " has presets");
		for (int i = 0; i < t.size(); i++) {
			check(t.rows()[i].length == arity, name + " row " + i + " has " + arity + " knobs");
			check(t.match(t.knobs(i)) == i, name + " preset " + i + " matches itself");
			for (int j = i + 1; j < t.size(); j++) {
				check(!Arrays.equals(t.rows()[i], t.rows()[j]), name + " presets " + i + " and " + j + " differ");
			}
			// Editing any single knob must read Custom.
			for (int k = 0; k < arity; k++) {
				int[] edited = t.knobs(i);
				edited[k] += 1;
				check(t.match(edited) == -1 || t.match(edited) != i, name + " preset " + i + " knob " + k + " edit leaves it");
				check(t.match(edited) == -1 || !Arrays.equals(edited, t.rows()[i]), name + " edit is a different row");
			}
			check(t.langKey(i).equals("nexomod.preset." + t.id() + "." + t.names()[i]), name + " lang key shape");
		}
		check(t.names().length == t.size(), name + " one name per row");
		check(t.match(custom) == -1, name + " arbitrary knobs read Custom");
	}

	private static void check(boolean ok, String what) {
		checks++;
		if (!ok) {
			System.err.println("FAIL: " + what);
			System.exit(1);
		}
	}
}
