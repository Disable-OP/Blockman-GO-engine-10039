# GCube HUD and JailBreak integration report

## Changes

- Labeled the existing diamond-wallet HUD value `GCube` and widened its panel. The displayed number still comes from the wallet value synchronized by the game server.
- Added the existing shared Lua base and JailBreak mode scripts to `engine-res-main/Script`.
- Added a standalone JailBreak profile that supplies default role data in memory and skips DB/Redis persistence and leaderboard calls.
- Added `tools/run-jailbreak-local.ps1` to configure a dedicated Windows GameServer launch and check for the map's required YAML configuration files.
- Updated the Windows server config parser and map path handling for that launcher profile.
- Set the Android Gradle wrapper to 4.6 to match the project's Android Gradle Plugin 3.2.1.

## Build status

No APK was produced. `assembleDebug` stopped while the Gradle wrapper tried to download Gradle 4.6 from `services.gradle.org`; the connection timed out. The checkout also has no staged Android native engine libraries (`libBlockMan.so` or `libGameServer.so`), so this report does not claim a runnable game APK.

Android SDK API 26 and Build Tools 26.0.2 were installed. A portable Java 8 JDK is available under the machine's `D:\WSBlockmanLauncher-fixed\deps` directory.

## Validation

- `git diff --check` completed without whitespace errors.
- No APK build or gameplay test completed.

## JailBreak map requirement

The local `g1003` map currently has only `config.yml`. JailBreak also needs the mode-specific police, criminal, chest, merchant, produce, block, location, vehicle, door, damage, strongbox, rank-NPC, and transfer-gate YAML files. The launcher script stops and lists missing configs before starting the server.
