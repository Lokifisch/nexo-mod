# Menu Skin and Themes

A neon re-skin of menus and buttons, which also applies to other mods' menu screens. Themes and backgrounds are **synced from the launcher** (`screen/NexoLauncherAppearance`, see [[Themes and Fonts]] and [[Options Sync]]).

The animated sky is a GPU shader (`NexoBackdrop`, `nexo_sky.fsh`). Below Minecraft 26.3 vanilla's vertex shader has no `layout(location=..)` on its outputs, so the mod defines `NEXO_UNLOCATED_VARYINGS` there; without it the background rendered black ([[Version Support]]).

Used by: [[Title Screen]], [[Quick Settings]], [[Mod Manager]], [[Emotes]] wardrobe, [[Capes]] screens. Pause menu also gets a see-through backdrop and the [[Server Tools]] Switch Server button.

Checked by `launcher-appearance-check` ([[Testing Tools]]).
