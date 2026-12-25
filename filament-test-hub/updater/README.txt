FILAMENT 2.0 / 26.4 updater
1. Extract both files into a convenient folder, outside Minecraft.
2. Fully close Minecraft, Minecraft Launcher (including its window), and other Java processes.
3. Double-click FILAMENT-Update.cmd before starting the testing profile.
4. The updater registers FILAMENT 26.4 automatically in the official launcher, then opens it if detected.
   It uses the existing Fabric Loader 0.20.1 version for Minecraft 26.4 and the isolated game directory
   %APPDATA%\.minecraft\filament-test-26.4. Select FILAMENT 26.4 to play.
   If the official Fabric version is absent, install it before retrying.
The updater downloads and verifies the Korean Vosk model once into the isolated FILAMENT config/sayit folder. It never changes standalone mods, saves or configuration. Only the dedicated FILAMENT launcher entry is added or repaired. Original launcher JSON files are backed up; other entries are preserved.
It selects only verified FILAMENT pre-releases, checks SHA-256 and stages before swap;
previous packs are retained in .filament-backup-* folders in the test directory.
No continuous background process or global PowerShell policy changes.
For this one-time 2.0 upgrade, use this new updater with both Minecraft and its launcher closed.

The updater installs the verified enhanced Java 25 runtime and agent in the FILAMENT game directory and enables them only for that profile.
The normal Minecraft title screen now has a FILAMENT mode button. Open it after leaving a world to apply compatible structural code changes and resource updates without closing Minecraft.
For incompatible updates, finish your current session and run the CMD again after closing Minecraft and the launcher.
