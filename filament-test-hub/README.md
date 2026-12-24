# FILAMENT Test Hub (26.4) — 0.1.0

This is a standalone **integration test profile**; the ordinary three mod repositories,
release branches, launcher installers and original JARs are not modified.

The integration workflow stages exact source revisions in disposable checkout folders,
applies narrow mode-gating/key adapters, and produces four separate JARs. Component mod IDs,
entrypoints, gameplay code, resources and network protocol are retained. The three adapter
JARs require the matching Hub and must not replace the normal standalone builds.

## Install
1. In the official launcher, duplicate/create a Fabric 26.4 installation (Loader 0.20.1,
   Java 25). Give it a **new empty game directory**, e.g. `.minecraft/filament-test-26.4`.
2. Download the `filament-test-26.4` workflow artifact ZIP, extract its four JARs plus
   matching Fabric API into that installation's `mods` folder. No ordinary mod JARs
   should be installed in this profile alongside the adapters.
3. Start this profile. Select the mode from the FILAMENT title menu, then create/open
   that mode's own test world. Returning to title saves/closes the old world; click
   a different mode. There is no process restart. The first Say It voice model setup
   may need the normal model download.
4. Leave the current world before choosing another mode. Do not use original saves
   in the test profile. All saves are under `filament-worlds/<mode>/saves`, with
   independent vanilla storage sources. Regular `saves` is not imported.
5. To update code, rebuild the pack and restart; Fabric cannot hot-reload mod binaries.

Singleplayer local test only. Registry objects and assets remain loaded for all three
mods; active gameplay hooks, startup UI, HUD and shared keys are selected per mode.
This is not a production release or a guarantee of compatibility with other mods,
dedicated servers, multiplayer servers, live microphone hardware, or all gameplay.
Pinned source revisions are in scripts/stage.py. Adapter anchor checks intentionally
fail if sources drift. No existing launcher profiles or saves are migrated.
