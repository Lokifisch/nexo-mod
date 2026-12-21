# Porting to a new Minecraft version

The tree targets the newest Minecraft. This file is the checklist; add a section
for each bump so the next one starts from what actually broke.

## Every bump

1. Bump `minecraft_version`, `loader_version`, `loom_version`, `fabric_api_version`
   in `gradle.properties`, and `minecraft` / `fabricloader` in `fabric.mod.json`.
2. `JAVA_HOME=/usr/lib/jvm/java-27-openjdk gradle build --no-daemon` and fix compile errors.
3. `python3 tools/verify_mixins.py` (run `gradle classes` first; it reads the compiled mixins). There are no
   refmaps, so a stale mixin target is only a runtime crash otherwise.
4. Run the matching `tools/*/run.sh` for each area touched.
5. Dev tour: `NEXOMOD_DEV_TOUR=cold`, then the backdrop/capes tours.
6. Check bundled libraries (Player Animation Library) have a build for the new version.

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

- A mixin target that no longer exists (see `verify_mixins.py`).
- F3 coordinate obscuring not being active (planned: startup self-check).

## Mixin rule that bit 26.4

`@Shadow`, `@Accessor` and `@Invoker` only see members declared on the mixin's own
target class (checked in sponge-mixin 0.17.5: `MixinPreProcessorStandard`,
`AccessorInfo`). When Mojang moved `name` and `valueStringifier` up to
`AbstractCycleButton`, the old `@Shadow` on `CycleButton` failed at startup while the
build stayed green. `verify_mixins.py` now errors on that. The fix is a mixin on the class
that declares the member (`AbstractCycleButtonAccessor`).
