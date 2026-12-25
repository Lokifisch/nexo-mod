# Testing Tools

The mod has no Java unit tests and no CI. Checks are standalone `javac` programs under `tools/`, each with a `run.sh`; run the matching one after touching its area.

- `verify_mixins.py --mc <mc>`: mixins still apply ([[Build System]])
- `armorbar-check`: [[HUD]] armour bar layout
- `badge-format-check`: wire format shared with [[Badge Service]]
- `cape-physics-check`: [[Wavy Cape Physics]]
- `emote-wire-check`, `emote-preview-check`: [[Emotes]] against the real [[Emote Service]]
- `jni-symbol-check`: [[Native FFI Contract]]
- `hotload`: [[Hotload]]
- `replay-check`: [[Replay Buffer]]
- `waypoint-check`: [[Waypoints]]
- `windowtitle-check`, `defaultserver-check`: [[Server Tools]]
- `launcher-appearance-check`: [[Menu Skin and Themes]] sync with the launcher
- `skin-png-check`, `keycode-check`, `stats-check`, `preset-check`, `screenshots-check`, `smoke`

Dev screenshot tour: `NEXOMOD_DEV_TOUR=<name>` with `./gradlew runClient` takes screenshots of mod screens without driving the game. The user tests the game themselves.
