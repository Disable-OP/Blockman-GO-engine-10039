# Native map URL loading contract

## URL selection

The Android app's URL selector stores a map ZIP URL per game type. URLs must be HTTP(S), include a host, and have a path ending in \`.zip\`; signed query parameters are allowed. HTTPS is strongly preferred. The native loader receives the selected URL through \`Dispatch.mapUrl\` and downloads/extracts it.

## What qualifies as a map URL

The C++ \`GameClient::MapManager\` does not accept an arbitrary ZIP of minigame scripts as a playable world. It expects a native Blockman map archive with the folder layout consumed by the engine's map resource loader and a valid \`checksums.md5\` file. The loader extracts the archive, verifies file checksums and file count, then registers map-specific block mappings, language data, and dynamic resources.

The scripts/resources packaged under \`assets/minigames\` and later bundled as \`minigames-pack.zip\` are different input data. They are useful only when a compatible runtime/server loader explicitly imports them. They should not be passed to \`Dispatch.mapUrl\` as though they were complete world maps.

## Chunk loading is separate from asset loading

The client map downloader loads the map's client-side resources. The current local server creates an Anvil region directory and uses a disk-first, generate-on-miss chunk provider. A remote native map ZIP will not automatically populate that server's \`r.x.z.mca\` region files. To load every chunk of a static map, a compatible server world/region format must be mounted before the authoritative server starts, or a map-specific generator/script must create the blocks. No generic URL can guarantee this without validating the archive's actual format and coordinate bounds.

The map cache must be checked against the source URL and checksum, not just the ZIP filename; otherwise signed URLs, same-filename archives, interrupted downloads, or stale extracted files can make the wrong map appear loaded. Map loading also must reject ZIP path traversal before extracting untrusted archives.


**Important layout note for this engine fork:** unlike the conventional Minecraft Java `region/` subfolder, this repository's `ServerWorld::createChunkService()` passes `Root::getMapPath()` directly to `AnvilManager`; `getAnvilFilePath()` appends `r.x.z.mca` to that exact path. Static-map archives for this server must therefore place region files at the root of the server map directory. Archives with a nested `region/` must be normalized or converted before staging.
