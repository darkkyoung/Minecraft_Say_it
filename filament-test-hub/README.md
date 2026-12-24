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
   a different mode. There is no process restart. The updater now installs the pinned Korean Vosk model once into this profile
   before starting Minecraft. Older updater clients can also obtain the model
   on the first Say It microphone initialization. Subsequent starts use the
   local extracted model. The optional Hybrid model is opt-in for a new
   FILAMENT profile; live short-syllable recognition remains enabled.
4. Leave the current world before choosing another mode. Do not use original saves
   in the test profile. All saves are under `filament-worlds/<mode>/saves`, with
   independent vanilla storage sources. Regular `saves` is not imported.
5. The hub displays the loaded component versions. Each time the hub returns from
   a world (and on first opening), a bounded asynchronous request looks for a
   newer verified FILAMENT release. An offline/rate-limited check never disables
   gameplay. Run the latest CMD once with Minecraft and the official launcher
   closed. It extracts filament-agent.jar from the verified core and adds
   -javaagent:filament-agent.jar only to the FILAMENT installation. A manual
   installation without this option can still play, but cannot apply patches.
   Return to the hub after closing the world and select Hot Reload. Only the
   small filament-hot.zip is downloaded and verified against the GitHub asset
   digest. Method changes are applied together via JVM class redefinition.
   An accepted patch is cached per base build and restored on the next hub visit
   after launch. Remove .filament-hot with the game closed to reset the cache.
   Unsupported changes keep the running game open. For a changed hub, resources,
   mixins, dependencies or class structure, run the latest updater manually after
   quitting. Existing static state and initialization callbacks are not rerun.
   Only use this profile for trusted development builds.

Singleplayer local test only. Registry objects and assets remain loaded for all three
mods; active gameplay hooks, startup UI, HUD and shared keys are selected per mode.
This is not a production release or a guarantee of compatibility with other mods,
dedicated servers, multiplayer servers, live microphone hardware, or all gameplay.
## Automatic integration
Say It main and voice-kws-real pushes request the integration workflow immediately.
BountyHunter main and BedDefense mc/26.4 pushes have separate
`filament-dispatch.yml` workflows that call the central `filament-auto.yml`
workflow through a repository-scoped Actions token. Set the repository Actions
secret `FILAMENT_DISPATCH_TOKEN` in each of those two repositories using a
fine-grained token for **only** Minecraft_Say_it with Actions: Read and write
(metadata read is automatic). Do not share this token in chat or commit it.
Without the token the dispatch job emits a warning and the central schedule
(30-minute polling) still works. Manual Run workflow remains available in Say It.
Existing individual build and release workflows are unchanged. GitHub may delay
scheduled runs; event-driven workflows are queued immediately, subject to capacity. The source streams are BountyHunter
`main`, BedDefense `mc/26.4`, and Say It `voice-kws-real` (current live KWS preview).
Say It switches to compatible main only when its version supersedes the preview.
The exact immutable revisions are recorded in each release manifest. Only 26.4 with
the compatible loader/API is accepted. Changes to mode-gating anchors or registered
hook inventory stop publication until reviewed. The real Minecraft switching test
and Windows PowerShell updater tests must pass. The actual Say It Vosk model
bootstrap and short decoder are tested in an empty profile with PCM silence; a
physical microphone is not exercised. An unchanged fingerprint skips
the build. Other launcher profiles and saves are not migrated. If a source moves to a
new development branch, update scripts/resolve.py explicitly.
