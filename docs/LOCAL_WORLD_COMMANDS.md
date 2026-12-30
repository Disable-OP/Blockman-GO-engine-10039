# Local-world commands and current compatibility contract

The in-process Android world accepts player-facing commands through chat. The server remains authoritative; the client mirrors the movement capability for immediate responsiveness and sends the same command to the server.

## Commands

- \`/gamemode creative\` — enables creative capabilities, flight, build permission, and damage immunity for the current player.
- \`/gamemode survival\` — disables creative flight/damage immunity while keeping building permission enabled.
- \`/items\` or \`/items <page>\` — lists the server's registered item IDs in pages of eight. This registry is the source of truth; an item that is not registered cannot be granted by this command.
- \`/give <itemId> <count>\` — grants a registered item to the current player's inventory, with count limited to 1–2304 per command.

The command implementation currently lives in \`engine-main/server/src/Network/GameCmdMgr.cpp\`, with local-client capability mirroring in \`engine-main/client/Src/Blockman/GUI/gui_chat.cpp\`.

## Crafting and ghost-item investigations

Crafting must be authoritative: a client-side recipe preview is not an item grant. The client asks the server to craft the selected recipe; the server's \`ItemCrafter\` checks ingredients and output capacity before mutating inventory. The recipe catalogue is populated from engine recipe JSON files, with compatibility handling for shaped/shapeless patterns on the friend branch.

This branch does not claim that every external recipe pack is compatible. Different client/server recipe registration orders or unsupported recipe JSON can make a preview differ from the server result. A runtime crafting test must verify that ingredients are consumed once, the output enters authoritative inventory, and the same output remains after closing/reopening the inventory. No Clothes feature is included.

## Chunk loading contract

The server world uses Anvil region files under \`<mapDir>/region/r.<x>.<z>.mca\`. It loads stored chunks and generates/saves chunks missing from those region files. The client map URL loader handles a different layer: a native map ZIP with the engine's folder layout and a complete \`checksums.md5\` manifest.

The Android preloader stages map files before server initialization and refuses to call a URL-loaded resource/script bundle a static world when there are no region files in the server's exact \`region/\` directory. It does not convert an arbitrary Blockman GO resource archive or Lua minigame pack into Anvil terrain. That format conversion, if required by a specific archive, must be implemented and verified against that archive's actual data.

## Remote multiplayer contract

The online rooms endpoint stores authenticated room metadata and returns the direct native host/port only when configured. Android connects directly to that host; Vercel does not proxy RakNet/UDP. Production multiplayer still requires a deployed native server that speaks this engine's protocol, supports the selected game type and more than one player, and validates the online account/session identity. The local Android in-process server remains a single-player server.


For this engine fork, the Anvil manager enumerates the map directory itself and reads `r.<x>.<z>.mca` files at its root. Do not assume the standard nested Minecraft Java `region/` folder without converting the archive.
