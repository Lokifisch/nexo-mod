# Version Support

The newest Minecraft always gets the code; older versions are a thin layer on top, built from the same tree with `-Pmc=` ([[Build System]]).

Targets: 26.4.1 (default), 26.4, 26.3, 26.2, 26.1, 26.1.1, 26.1.2, and 1.21.11, 1.21.10, 1.21.9. The last two have no gizmo overlays. 1.21.11 is the only obfuscated target: it switches to the remapping Loom, Java 21 and refmaps.

Minecraft 26.1 and newer is unobfuscated, so Loom runs non-remapping and no mappings exist.

The launcher picks the release whose `minecraft_version` matches the instance ([[Nexo Mod Install Policy]]), and the website offers a version menu ([[Website]]). What each version gives up is in `docs/PORTING.md`.

Things that differ per version: the shader backdrop ([[Menu Skin and Themes]]), the title figure ([[Title Screen]]), the animation library ([[Emotes]]).
