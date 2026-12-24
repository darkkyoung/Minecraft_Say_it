FILAMENT Test Hub 26.4 updater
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
Close Minecraft before another update; switching between modes still needs no restart.

The updater installs a Java agent in the FILAMENT game directory and enables it only for that profile.
Select Hot Reload after leaving a world to apply compatible code changes without closing Minecraft.
For incompatible updates, finish your current session and run the CMD again after closing Minecraft and the launcher.
