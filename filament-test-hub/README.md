# FILAMENT Test Hub (26.4) — 0.1.0

This is a standalone **integration test profile**; the ordinary three mod repositories,
release branches, launcher installers and original JARs are not modified. The scheduled dispatch workflow is stored on Say It’s default branch solely to satisfy GitHub Actions scheduling; test releases use a separate tag and asset namespace.

The integration workflow stages exact source revisions in disposable checkout folders,
applies narrow mode-gating/key adapters, and produces four separate JARs. Component mod IDs,
entrypoints, gameplay code, resources and network protocol are retained. The three adapter
JARs require the matching Hub and must not replace the normal standalone builds.

## Install
1. Make sure Fabric Loader 0.20.1 for Minecraft 26.4 is installed in the official launcher.
   Close Minecraft and the official launcher completely.
2. From the [FILAMENT pre-releases](https://github.com/darkkyoung/Minecraft_Say_it/releases),
   download `FILAMENT-Updater.zip`, extract it, and double-click `FILAMENT-Update.cmd`
   before launching the test profile. This checks GitHub and installs only the
   five verified test JARs in `%APPDATA%/.minecraft/filament-test-26.4/mods`.
   It also adds or repairs the dedicated **FILAMENT 26.4** launcher entry and opens
   the official launcher, even if the installed pack is already up to date.
   Alternatively extract `filament-test-26.4.zip` manually into that test directory and
   create a matching Fabric 26.4 installation with that game directory.
   Do not install ordinary standalone JARs in the test directory.
3. Start this profile. Select the mode from the FILAMENT title menu, then create/open
   that mode's own test world. Returning to title saves/closes the old world; click
   a different mode. There is no process restart. The first Say It voice model setup
   may need the normal model download.
4. Leave the current world before choosing another mode. Do not use original saves
   in the test profile. All saves are under `filament-worlds/<mode>/saves`, with
   independent vanilla storage sources. Regular `saves` is not imported.
5. Before the next play session, close Minecraft and the launcher, then run the same updater.
   If nothing changed, it leaves the files alone. When a new pack is verified,
   it downloads and checks the entire pack and each JAR, then swaps only the mods
   directory, retaining a backup. Fabric cannot hot-reload mod binaries.
   The updater is not a background process. It adds/repairs only its dedicated
   installation entry, backs up launcher profile JSON when changed, and preserves
   existing unrelated entries and settings.

Singleplayer local test only. Registry objects and assets remain loaded for all three
mods; active gameplay hooks, startup UI, HUD and shared keys are selected per mode.
This is not a production release or a guarantee of compatibility with other mods,
dedicated servers, multiplayer servers, live microphone hardware, or all gameplay.
## Automatic integration
A scheduled workflow checks every 30 minutes, plus manual dispatch and integration
branch pushes. GitHub may delay scheduled runs. The source streams are BountyHunter
`main`, BedDefense `mc/26.4`, and Say It `voice-kws-real` (current live KWS preview).
Say It switches to compatible main only when its version supersedes the preview.
The exact immutable revisions are recorded in each release manifest. Only 26.4 with
the compatible loader/API is accepted. Changes to mode-gating anchors or registered
hook inventory stop publication until reviewed. The real Minecraft switching test
and Windows PowerShell updater tests must pass; an unchanged fingerprint skips
the build. Other launcher profiles and saves are not migrated. If a source moves to a
new development branch, update scripts/resolve.py explicitly.
