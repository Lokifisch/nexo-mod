package dev.nexoclient.nexomod.screen;

/**
 * Preset tables for modules with several knobs. A preset is a row of ints, one per knob,
 * in the order the module's {@code NexoConfig} accessor lists them (enums by ordinal,
 * booleans as 0/1). {@link NexoConfig} applies a row and reads the live knobs back through
 * {@link Table#match}, so a module reads "Custom" the moment any knob is edited — nothing
 * remembers which preset was picked.
 *
 * <p>Imports no Minecraft class, so {@code tools/preset-check} can run it with plain javac.
 */
public final class NexoPresets {
	/** Knobs: shape ordinal (PLUS_GAP, PLUS, DOT, CIRCLE), colour 0xRRGGBB, size, thickness, gap, outline, cooldown. */
	public static final Table CROSSHAIR = new Table("crosshair",
			new String[] {"classic", "precise", "bold", "dot", "ring"},
			new int[][] {
					{0, 0x00FF66, 5, 1, 2, 1, 1},
					{0, 0xFFFFFF, 3, 1, 3, 1, 0},
					{1, 0xFF3333, 8, 2, 0, 1, 1},
					{2, 0xFFFFFF, 4, 1, 0, 1, 0},
					{3, 0x33CCFF, 4, 1, 2, 1, 0}});

	/** Knobs: orientation ordinal (VERTICAL, HORIZONTAL), off-hand, held item, durability ordinal (PERCENT, VALUES, NONE), warn percent. */
	public static final Table ARMOR_HUD = new Table("armorHud",
			new String[] {"minimal", "standard", "detailed"},
			new int[][] {
					{0, 0, 0, 2, 20},
					{0, 1, 0, 0, 20},
					{1, 1, 1, 1, 30}});

	private NexoPresets() {
	}

	/** One module's presets. {@code names} double as the tail of the lang key {@code nexomod.preset.<id>.<name>}. */
	public record Table(String id, String[] names, int[][] rows) {
		public int size() {
			return rows.length;
		}

		/** A copy of preset {@code index}'s knobs. */
		public int[] knobs(int index) {
			return rows[index].clone();
		}

		/** The preset whose every knob equals {@code live}, or -1 for Custom. */
		public int match(int[] live) {
			for (int i = 0; i < rows.length; i++) {
				if (java.util.Arrays.equals(rows[i], live)) {
					return i;
				}
			}
			return -1;
		}

		/** What a click on a "next preset" button picks: the one after {@code current}; from Custom, the first. */
		public int next(int current) {
			return current < 0 ? 0 : (current + 1) % rows.length;
		}

		public String langKey(int index) {
			return "nexomod.preset." + id + "." + names[index];
		}
	}
}
