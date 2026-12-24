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

After installing this build, the FILAMENT menu checks for verified updates whenever it opens and displays loaded mod versions. Use the in-game update action to quit safely, install, and reopen the official launcher; click Play on FILAMENT 26.4. The CMD remains available if the in-game updater cannot run.
