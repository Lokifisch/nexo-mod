# Build System

Needs JDK 25 or newer (`--release 25`). The system default is JDK 21; JDK 27 is installed. The Gradle wrapper cannot run on 27, so the system Gradle is used:

`JAVA_HOME=/usr/lib/jvm/java-27-openjdk gradle build --no-daemon`

- `-Pmc=<version>` picks the Minecraft version ([[Version Support]]). The default comes from `versions/default`.
- Per-version loader, Loom, Fabric API and Player Animation Library live in `versions/<mc>.properties`.
- Line directives `//#if >=26.4 … //#else … //#endif` and `//#only` are resolved by `preprocess*Java` into `build/preprocessed/` before compiling. Regex tiers rewrite model construction on older versions.
- Outputs: `nexomod-<v>.jar` (Tactical) and `nexomod-legit-<v>.jar` (Legit), see [[Two Editions]]. Non-default builds are named `nexomod-mc<ver>-<v>.jar`.
- `-Pnexo_native_skip=true` builds without the [[Rust Core]].
- Player Animation Library is bundled on 26.3 and below, but compiled against only (never bundled) on 26.4+; the launcher installs it ([[Emotes]], [[Nexo Mod Install Policy]]).
- After building, run `tools/verify_mixins.py --mc <mc>` ([[Testing Tools]]).

Next: [[Release Process]].
