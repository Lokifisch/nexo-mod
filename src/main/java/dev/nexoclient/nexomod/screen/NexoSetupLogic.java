package dev.nexoclient.nexomod.screen;

/**
 * Whether the first-run setup wizard counts as already done. Pure so
 * {@code tools/preset-check} can run it: the wrong answer here is either a wizard nobody
 * asked for on an install that has run for months, or a fresh install that never sees it.
 */
public final class NexoSetupLogic {
	private NexoSetupLogic() {
	}

	/**
	 * @param fileExisted whether the config file was there before this launch. Every file this
	 *                    version writes carries the flag, so a file without it was written by a
	 *                    version that had no wizard: an existing install.
	 * @param readFailed  the file exists but could not be read. Nothing is known, so the answer is
	 *                    "done": better a missed wizard than one that reopens on every launch
	 *                    while the file stays unreadable.
	 * @param saved       the stored {@code setupDone} value, or null when the key is absent
	 */
	public static boolean setupDone(boolean fileExisted, boolean readFailed, String saved) {
		if (readFailed) {
			return true;
		}
		if (saved != null) {
			return Boolean.parseBoolean(saved.strip());
		}
		return fileExisted;
	}
}
