# Minigame archive audit

Audited user-supplied archives (2026-12-25):

| Outer archive | Size | Nested packages |
|---|---:|---|
| `BedwarsAll.zip` | 186,394,962 bytes | g1046 lobby, g1061 single, g1062 two-player, g1063 4v4v4v4, g1065 10v10 |
| `SkyBlockAll.zip` | 147,810,188 bytes | g1048 SkyBlock (includes an appres bundle and two game-data versions), g1049 Mining Area |
| `g1014 Jail Break.zip` | 4,804,804 bytes | g1014 appres bundle and game-data bundle |

The inner appres bundles include thousands of resources (textures, meshes, effects, animation data, JSON, map-region `.mca` files, and binary/script payloads). The per-mode bundles contain `config.yml`, `map.yml`, Lua and binary files, CSV settings, and/or schematic/map data. Some script payloads are not plain UTF-8 Lua when inspected, so they must be consumed by the compatible runtime rather than treated as ordinary text.

## What this repository change wires

- The Android launch sequence now calls the loading screen before login/register.
- The main lobby exposes BedWars, SkyBlock, Jail Break and related mode selections.
- BedWars mode IDs are represented separately: `g1046`, `g1061`, `g1062`, `g1063`, `g1065`.
- SkyBlock's main mode `g1048` and Mining Area `g1049` are linked in the same mode picker.
- A selected `g####` game type is passed into the native client's local dispatch instead of always hardcoding `g_local`.
- `tools/import-minigame-archives.py` extracts nested appres resources to Android assets and preserves per-game data under `assets/minigames/<game-id>/`. The archive payloads are not committed to Git because the appres bundles are large binary assets.

## Runtime limitation — do not call the modes playable yet

The current standalone `ServerService` starts the generic local world generator. Its local dispatch uses an empty `mapUrl`, and the server has not yet been changed to load the proprietary per-minigame configs, maps, and game rules. Passing `g1061` or `g1048` to the client is only a routing/UI integration step; it does **not** prove the matching minigame works. The local profile login is also not official Blockman GO account authentication or online matchmaking.

A complete playable integration still needs:
1. Import the original appres and mode bundles using the script.
2. Trace how the original runtime resolves game ID, map ID, `Loader.lua`, `map.yml`, and game config paths.
3. Adapt the local server to load the selected mode and map rather than generating the generic test world.
4. Verify each mode with an Android Release build and device/emulator logs; verify SkyBlock ↔ Mining Area transitions and BedWars lobby → mode transitions.
5. Keep unavailable modes disabled until their matching packages are supplied.

## Local import example

```bash
python3 tools/import-minigame-archives.py \
  --bedwars /path/to/BedwarsAll.zip \
  --skyblock /path/to/SkyBlockAll.zip \
  --jailbreak "/path/to/g1014 Jail Break.zip"
```

By default, existing files are preserved. Back up the project before using `--overwrite`. Extracted content can substantially increase the APK size; inspect staged file sizes before producing a release.


## CI archive discovery fix

The Android workflow no longer assumes case-sensitive hard-coded download URLs. It queries the Archive.org metadata endpoint for the `blockmango` item, selects the BedWars/SkyBlock bundles, all top-level `g####.zip` packages, and `appres-*.zip` resource bundles, then downloads each file using its exact metadata filename. Downloads are retried and checked against the metadata size before extraction. The importer accepts repeated `--extra` archives and recognizes configs nested below the archive root.

This broadens resource coverage and fixes the prior 404 caused by guessing file URL capitalization/names. It does not itself implement proprietary game rules in the local server; a green build only verifies that packages were staged and the Android app compiled.
