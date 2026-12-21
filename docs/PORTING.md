# Porting to a new Minecraft version

The tree targets the newest Minecraft (`versions/default`). One older version can be kept
buildable beside it, for testing and backported fixes, with the layer below. Today: 26.4 (default),
26.4.1, 26.3, 26.2 and 26.1 / 26.1.1 / 26.1.2. Each was built, mixin-verified and smoke-run
(`tools/smoke/run.sh <mc>`); none has been played.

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

  Predicates: `>= <= > < ==` against the target; several terms in one predicate must all hold
  (`>=26.2 <26.3`). `//#elseif <pred>` adds a branch and blocks may nest. Directives inside a string or
  block comment are not special-cased; do not write one there.
- Renames that are purely mechanical are not marked in the source: `legacyGuiRewrites` in `build.gradle`
  regex-rewrites them for targets below 26.2 (before 26.2 the screen, overlay and toast state lived on
  `Minecraft`, HUD pieces on `Gui`). Source is written for the new names.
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

## What older targets give up (26.2 and below)

Nothing is dropped any more except what has no equivalent there:

- **26.2 and 26.1.x** keep `/locate`, the seed generators and the client clock override (older worldgen and clock
  calls sit in `//#else` branches), the GPU sky shader backgrounds (three pipeline builders in `NexoBackdrop`:
  26.3+, 26.2, 26.1; each falls back to the plain background if its pipeline will not compile), and the 3D skin and
  cape previews (`NexoCompat.legacyModel` wraps the hand-baked models in a `PlayerModel`, which is what vanilla's
  GUI draw takes before 26.2; a cape root becomes a player with every part but the cape hidden).
- File dialogs use tinyfd instead of SDL before 26.3 (SDL arrives with LWJGL 3.4.3).
- 26.1 has no friend list, so account switches only rebuild the block list there.
- Smoke runs prove the pipelines build and the mixins apply, not that the pictures look right: the sky shader and
  the previews on 26.1/26.2 have not been looked at.

## 1.21.11 (remapped target, `-Pmc=1.21.11`)

The one obfuscated target. `versions/1.21.11.properties` sets `remap=true`, which makes `build.gradle`:

- apply `net.fabricmc.fabric-loom-remap` instead of the non-remapping plugin (both are declared `apply false`),
  with `mappings loom.officialMojangMappings()`, `modImplementation` for the loader, Fabric API and PAL, and
  `--release 21`;
- turn on the legacy Mixin annotation processor with one refmap per source set (`nexomod-refmap.json`,
  `nexomod-tactical-refmap.json`), which Loom then names in each mixin config;
- remap the legit jar too (`legitJar` becomes the `-dev` input of `remapLegitJar`, which takes the nested-library
  list from `remapJar`);
- run `preUnobfRewrites` over the preprocessed source: the GUI draw calls and `extractX` methods get their pre-26.1
  names (`drawString`, `renderItem`, `render`, `renderWidget`...), fabric API classes their old names
  (`KeyBindingHelper`, `ClientCommandManager`, `TooltipComponentCallback`, `WorldRenderEvents`), and `ChunkPos`
  record accessors become fields. Entity renderers keep `extractRenderState`.

What it gives up or changes there (`mixins_exclude` and `//#if <26.1` branches):

- **No hot loader** (`hotload/` is a stub; it needs `java.lang.classfile`, Java 24+): the mod store installs for
  the next start.
- **No `/locate` or seed generators**: they are the 26.x generators and a 1.21.11 world needs different ones.
- **Fullbright** reaches vanilla's "Bright" (gamma 1.0), not past it: the lightmap is filled from the gamma option
  and 1.21.11 has no state object to overwrite.
- **Chat** loses the player-versus-system source (`GuiMessageSource` is 26.1+): the sender hint alone decides.
- **Compact chat** drops an entry's wrapped lines by their end-of-entry flag, since a line no longer knows its message.
- **F3 targeted block and fluid** run vanilla's entry into a buffer and shift the coordinate header, instead of
  subclassing it.
- The DebugScreenEntries swap is the `<26.4` registration path (`install()`), not the mixin.

Checked 2026-12-21: both jars build, `verify_mixins.py --mc 1.21.11 --minecraft-jar <named jar>` resolves all 74
selectors, `tools/smoke/run.sh 1.21.11` passes in the dev client. **Not checked:** a jar from `build/libs` run in a
real launcher instance (the refmap is what makes the production jar work), the sky shader and the previews, anything
by playing. Pass `--minecraft-jar` to the verifier here: its default jar is the unobfuscated one.

## 1.21.10 and 1.21.9 (`-Pmc=1.21.10`, `-Pmc=1.21.9`)

Same remap setup as 1.21.11, plus `pre12111Rewrites` (and `pre12110Rewrites` for 1.21.9) in `build.gradle`:
`Identifier`->`ResourceLocation`, `Util`/`PlayerModel`/`RenderTypes` packages, `CycleButton.builder` through
`compat/NexoCycle`, `renderContents`->`renderWidget`, `Screen.resize(Minecraft,...)`, F3 visibility
(`isF3Visible`/`toggleF3Visible`). What these two give up, beyond the 1.21.11 list:

- **Nothing draws through gizmos.** 1.21.11 introduced them; `compat/gizmos` is a set of no-op stubs. TNT timer, ore
  highlight, chunk border, light overlay, trajectory, bedrock finder and damage numbers are therefore inert (they
  compile and register nothing visible). On 1.21.9 there is also no `WorldRenderEvents`, so their hooks are dropped.
- **No themed sliders, cycle buttons or button rows, and no No-Render hitbox** (`mixins_exclude`: `NeonSliderMixin`,
  `NexoCycleButtonMixin`, `NexoPlainButtonMixin`, `NoRenderHitboxMixin`). Plain buttons are themed by wrapping
  `blitSprite` in `AbstractButton.renderWidget` (`NeonButtonMixin`, `<1.21.11` branch).
- Spears are not in the armed-player check (no `ItemTags.SPEARS`); the title card's server ping uses the old
  `pingServer` signature.

Checked 2026-12-21: compile, `verify_mixins.py` (0 errors) and `tools/smoke/run.sh` pass for both. Not checked: real
launcher run, the PAL pin (`1.1.3+mc.1.21.9`, used for both), anything by playing.

**1.21.8 and older are not supported.** Trying 1.21.8 (no properties file kept): 1.21.9 introduced
`Avatar`, `net.minecraft.client.input`, `SubmitNodeCollector`/`AvatarRenderState` and the debug-screen components
package that the code uses, so going lower is a separate port (about 110 errors at first count), not a rewrite rule.
