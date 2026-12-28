# JailBreak and GCube integration

The client toolbar's diamond wallet display is labeled **GCube**. It reads `Wallet::getDiamonds()`, so the number updates from the existing server wallet packet instead of being a client-only override.

The original JailBreak Lua source is under `engine-res-main/Script/g1001_g1030/JailBreak/src`; shared `base.*` Lua modules are under `engine-res-main/Script/Common`. The existing role-choice GUI in `Media/GUI/UI/JailBreakRoleChoice.json` is used by those scripts.

`ScriptMain.lua` enables `JailBreakLocalMode`. In that profile, role selection gets default level-one data in memory, and DB/Redis persistence and rank requests are skipped. Set the flag to `false` only when the server has the original DB/Redis services and game data endpoints configured.

## Start the Windows server

Run `tools/run-jailbreak-local.ps1` with the built `GameServer.exe` and a `res/client` folder containing `map/<MapName>` and the engine runtime resources. The map folder must be named by `-MapName`, and must contain the JailBreak map's complete YAML config set. The script checks the required files before starting.

```powershell
.\tools\run-jailbreak-local.ps1 `
  -ServerExe 'D:\path\to\GameServer.exe' `
  -MapRoot 'D:\path\to\res\client' `
  -MapName 'm101'
```

The Windows config parser now accepts `testgamedatadir` so this profile can locate the map folder. The linked engine checkout has the JailBreak client UI and Lua, but does not include the map-specific YAML files. The local `games\g1003\res\map\m101` folder was checked and currently has only `config.yml`; it is missing the role, location, shop, and other configs, so the complete game cannot start until the full JailBreak map data is supplied.
