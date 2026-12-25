# FILAMENT 2.0 — Minecraft 26.4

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
3. The latest updater also downloads the pinned JetBrains Runtime 25
   (Windows x64, SHA-512 verified) into the isolated game directory and
   configures only the FILAMENT profile with `-XX:+AllowEnhancedClassRedefinition`
   and the existing verification agent. This is a one-time migration from 1.x.
   Do not use an old saved updater script for this migration.
4. Start the profile. The normal Minecraft title screen, panorama, menus and
   buttons remain intact. **FILAMENT 2.0 · 모드 선택** opens the three test modes
   and the in-game update panel. Each mode has its own save root under
   `filament-worlds/<mode>/saves`. Returning to the title restores the normal
   profile save source; it never imports or moves other installations' worlds.
5. When the title returns from a world, an async GitHub check discovers the
   latest verified pack. Open FILAMENT and select the update button. The game
   stays open while the verified code/resource snapshot is downloaded.
   If offline or a patch is rejected, the existing pack remains available.
6. Vosk setup is still provisioned once in the private Say It config.
   Hybrid is opt-in. Existing configurations, saves and standalone builds remain separate.

## Live updates: what can change without closing Minecraft
- Current Fabric mod IDs, mixins, event registrations, native libraries and
  startup metadata remain in the installed layer. New gameplay classes are
  linked through the existing Fabric target classloader; changed existing
  classes are redefined together. Enhanced Java supports many additions to
  class methods/fields, including a new helper class used by a changed method.
- Texture, resource-pack model, language and related assets in the three mod
  namespaces are stored as a separate, verified overlay. Minecraft reloads it
  using its own resource system. Removing an installed asset masks the old
  resource. The overlay is private to FILAMENT, not a user's ordinary pack.
- The active version changes only after resource reload and code application
  succeed. A resource failure prevents code application; a code failure
  restores the previous resource selection. The prior versions remain cached.
  Cache restores on the first FILAMENT panel visit after launch.
- This is enhanced JVM redefinition plus classpath extension, **not arbitrary
  unloading of Fabric mods**. Existing static initializers cannot be safely
  rerun, registered callbacks cannot be arbitrarily recreated, and the JVM
  may reject some hierarchy, nest, record, superclass or lambda changes.
  Objects created before a structural update retain their old state; added
  fields use their JVM defaults unless gameplay initializes them. Updates
  are therefore only permitted at the idle test hub, after saving/exiting a
  world. Changes to the fixed layer, startup registration/initialization,
  non-resource-pack data or third-party libraries require the full updater.
  Removed classes may remain defined until the JVM exits.
- A new entity/registry ID, mixin, networking registration or native runtime
  change still requires a full install and restart. Newly added event hooks
  may need the integration adapter reviewed before a pack can be published.
  A regular JDK can play and apply supported method-body updates but cannot
  promise structural changes. Use the new FILAMENT updater for enhanced Java.
- No code from arbitrary repositories is loaded: patch digests, strict
  namespaces, entry lists and expanded sizes are verified. Keep this profile
  for trusted local development only.

Singleplayer local test profile. Vanilla title features are preserved; the
three mod registries are still present in this process. Compatibility with
unmodded multiplayer servers is not guaranteed. No standalone saves or
profiles are touched.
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
