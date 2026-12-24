FILAMENT Test Hub 26.4 updater
1. Extract both files into a convenient folder, outside Minecraft.
2. Fully close Minecraft (and other Java processes).
3. Double-click FILAMENT-Update.cmd before starting the testing profile.
4. The updater opens the official launcher if detected. In the launcher start the existing Fabric 26.4 / Loader 0.20.1
   installation with game directory %APPDATA%\.minecraft\filament-test-26.4.
   On first use, manually create this separate launcher installation.
The updater never changes standalone mods, saves, configuration or launcher profiles.
It selects only verified FILAMENT pre-releases, checks SHA-256 and stages before swap;
previous packs are retained in .filament-backup-* folders in the test directory.
No continuous background process or global PowerShell policy changes.
Close Minecraft before another update; switching between modes still needs no restart.
