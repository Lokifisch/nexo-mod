# Porting to a new Minecraft version

The tree targets the newest Minecraft (`versions/default`). One older version can be kept
buildable beside it, for testing and backported fixes, with the layer below. Today: 26.3 and 26.4.

## Building for a version

```sh
cd Mod
JAVA_HOME=/usr/lib/jvm/java-27-openjdk gradle build --no-daemon            # default (26.4)
JAVA_HOME=/usr/lib/jvm/java-27-openjdk gradle build --no-daemon -Pmc=26.3  # jars named nexomod-mc26.3-<v>.jar
python3 tools/verify_mixins.py --mc 26.3   # after `gradle classes mixinVerifyClasspath -Pmc=26.3`
```

The non-default target gets its own jar names, so it never overwrites the primary
`nexomod-<v>.jar` the release process and the launcher look for. The classes in `build/` belong to the
last version built; run the verifier right after building the version you pass to `--mc`.

## How the layer works

- `versions/<mc>.properties`: Minecraft, loader, Loom, Fabric API, Player Animation Library (bundled
  or external), the `fabric.mod.json` range, and mixins that exist only for that version.
  `settings.gradle` reads it to pick the Loom plugin version.
- Source that differs is marked with line directives, resolved by `preprocess{Main,Tactical}Java`
  into `build/preprocessed/` (blank lines replace dropped ones, so error line numbers match the source):

  ```java
  //#if >=26.4      26.4 and later
  ...
  //#else
  ...               older
  //#endif
  //#only >=26.4    first line of a file that exists only for those versions
  ```

  Predicates: `>= <= > < ==` against the target. No nesting. Directives inside a string or block
  comment are not special-cased; do not write one there.
- Both branches live in the file, so an IDE sees duplicates. That is the price of not depending on a plugin.
- Nothing about 26.3 is promised beyond "it builds and passes the mixin check". New code should be
  written shared (no directive) whenever it compiles on both.
- To add a version: add `versions/<mc>.properties`, compile, and wrap what breaks.
- To drop 26.3: delete `versions/26.3.properties`, then remove every `//#if <26.4` / `//#else` branch
  (keep the `>=26.4` text) and the `//#only >=26.4` lines.

## Checklist for a new bump

Add a section below for each bump so the next one starts from what actually broke.

## Every bump

1. Bump `minecraft_version`, `loader_version`, `loom_version`, `fabric_api_version`
   in `gradle.properties`, and `minecraft` / `fabricloader` in `fabric.mod.json`.
2. `JAVA_HOME=/usr/lib/jvm/java-27-openjdk gradle build --no-daemon` and fix compile errors.
3. `python3 tools/verify_mixins.py` (run `gradle classes` first; it reads the compiled mixins). There are no
   refmaps, so a stale mixin target is only a runtime crash otherwise.
4. Run the matching `tools/*/run.sh` for each area touched.
5. `tools/smoke/run.sh [mc]`: starts the dev client to the title screen, forces every mixin onto its target
   (`MixinEnvironment.audit`) and checks the F3 coordinate replacement is installed. Opens a window for ~30 s.
   Then the dev tours: `NEXOMOD_DEV_TOUR=cold`, the backdrop/capes tours.
6. Check libraries have a build for the new version. Player Animation Library: on 26.4+ it is a separate mod
   (1.3.0 refuses jar-in-jar); `versions/<mc>.properties` pins the Modrinth jar by SHA-256 and `fetchPal`
   downloads it to compile against. Bump `pal_url`, `pal_file` and `pal_sha256` together.

## 26.3 -> 26.4 (what broke)

| Area | Change | Where it landed |
|---|---|---|
| Screen rendering | `extractRenderState` / `extractContents` / `extractBackground` / `extractWidgetRenderState` lost `mouseX`, `mouseY`, `partialTick` (and `DeltaTracker`); read `graphics.mouseX()`, `mouseY()`, `partialTicks()`, `deltaTracker()` | ~80 call sites, all screens, HUD, mixins |
| Fabric events | `ScreenEvents.afterExtract` callback lost the mouse/tick arguments | screen mixins/hooks |
| Textures | `DynamicTexture` removed; textures are providers | `util/NexoTextures` |
| GUI pipelines | `RenderPipelines` -> `GuiPipeline`; `RenderPipeline` now `com.mojang.blaze3d.pipeline`; `blit` takes a `GuiPipeline`; no `getCompiledPipelineNullable` | `screen/NexoBackdrop` (sky shader) |
| F3 entries | entry list is a frozen registry; `DebugEntryPosition.GROUP` -> `DebugGroups.POSITION`; `extractInfo` gained a `DebugScreenDisplayer` | `DebugScreenEntriesMixin` swaps entries as vanilla registers them; `coords/ObfuscatedDebugEntries.replace` |
| Widgets | `isHoveredOrFocused()` -> `isHovered() \|\| isFocused()`; `visible` field -> `setVisible()`; narration method now required | screen widgets |
| Cycle button | `name` and `valueStringifier` moved up into `AbstractCycleButton` (protected) | `AbstractCycleButtonAccessor`, `NexoCycleButtonMixin` |
| Misc API | `Mth.clamp` -> `Math.clamp`; `Commands.hasPermission(Permissions...)`; `SimpleSoundInstance.forUI` gained a 3rd argument | scattered |
| Libraries | Player Animation Library 1.3.0 refuses jar-in-jar | compileOnly `libs/` jar, `fabric.mod.json` depends; the launcher installs it |

Lesson: most of the cost was signature churn on methods we override, which no
wrapper can absorb. Wrapper classes only pay for the structural items (textures,
pipelines, F3 entries, accessors).

## Not caught by the build

- A mixin target that no longer exists: `verify_mixins.py` (signatures) and `tools/smoke/run.sh` (applying).
- F3 coordinate obscuring not being active: `ObfuscatedDebugEntries.allInstalled()` is checked on every world
  join (error log plus a chat warning while hiding is on) and by the smoke run. If it fails while hiding is
  on, F3 is also closed every tick (in-memory only; nothing is saved).
- Releases: only the default Minecraft is released (see the `release-mod` skill); 26.3 stays test-only until
  the launcher picks a release per instance.

## Mixin rule that bit 26.4

`@Shadow`, `@Accessor` and `@Invoker` only see members declared on the mixin's own
target class (checked in sponge-mixin 0.17.5: `MixinPreProcessorStandard`,
`AccessorInfo`). When Mojang moved `name` and `valueStringifier` up to
`AbstractCycleButton`, the old `@Shadow` on `CycleButton` failed at startup while the
build stayed green. `verify_mixins.py` now errors on that. The fix is a mixin on the class
that declares the member (`AbstractCycleButtonAccessor`).
