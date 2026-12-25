# Release Process

The mod has no CI. Every release is manual and described by the `release-mod` skill.

1. Bump `mod_version` in `gradle.properties`, commit.
2. [[Build System]] builds both jars for each Minecraft version.
3. A hand-written `manifest.json` lists the editions with SHA-256 hashes.
4. Tag, then `gh release create` with both jars and the manifest.

Owner rule (2026-12-22): one release per mod version covering all Minecraft versions, not one per Minecraft version. That needs a manifest listing a jar per version, plus launcher and website resolver changes first.

Who consumes releases: the launcher ([[Nexo Mod Install Policy]], [[Launcher Self Update]] is separate) and the download page ([[Website]]). Editions: [[Two Editions]]. Versions: [[Version Support]]. Pre-release checks: [[Testing Tools]].
