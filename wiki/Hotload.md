# Hotload

`hotload/`: live loading and unloading of mods through a self-attached agent and `redefineClasses` (Mixin output is hoisted). Written from Hotwire's public description only, since its licence forbids reading its code ([[Third-party and Licences]]).

Limits: after one failed live load everything waits for a restart; mods loaded at startup cannot be unpatched; access wideners and preLaunch are refused. Check: `sh tools/hotload/run.sh` ([[Testing Tools]]). Driven by the [[Mod Manager]].
