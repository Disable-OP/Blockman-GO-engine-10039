# Standalone Client Roadmap

Target branch: `diagnostic/trace-viewer-ui`

## Current verified repository facts

- Android client module: `engine-main/client/Shells/Android/Blockmango/`
- Java activity and startup flow: `app/src/main/java/com/sandboxol/blockmango/EchoesActivity.java`
- Local in-process server integration: `app/src/main/java/com/sandboxol/blockmango/ServerService.java` and `EchoesGLSurfaceView.java`
- Native UI layout resources: `engine-res-main/Media/GUI/UI/` (includes `Menu.json`, `MenuPlayer.json`, `MenuPlayerItem.json`)
- Native language resources: `engine-res-main/Media/Lang/Text/` (includes `en.lang` and `zh.lang`)
- World-generation code: `engine-main/logic/Src/WorldGenerator/`
- World/chunk implementation: `engine-main/logic/Src/World/`
- Server-side world implementation: `engine-main/server/src/Blockman/World/`
- Android app assets currently include only `resources/game.ini` and `resources/version.json`; this is not a packaged map library.
- No dedicated checked-in folder named `maps`, `worlds`, or `levels` was found in the repository tree. Do not assume maps are stored in the Android `assets/resources` folder.

## Work plan (avoid fake functionality)

### 1. Runtime stability
- Keep the Android 15 fix replacing `MODE_WORLD_WRITEABLE` with `MODE_PRIVATE`.
- Preserve startup trace/diagnostic UI until the client is stable.
- Treat native crashes, Java exceptions, missing resources, and failed world generation as separate failure classes.
- Require a successful CI build and a device trace before calling a runtime issue fixed.

### 2. English localization
- English strings are in `engine-res-main/Media/Lang/Text/en.lang`; Chinese strings are in `zh.lang`.
- `LanguageManager.cpp` uses the language family to load `Media/Lang/Text/<language>.lang` and falls back to English if the selected language file is absent.
- The manager constructor defaults to `en_US`, but some UI text may be coming from a language setting, map-specific language data, or server/UI code. Trace the actual language-selection call before changing global behavior.
- Keep the language files' keys and formatting tokens synchronized; do not blindly replace Chinese strings in source.

### 3. Registration and login
- Do not reuse the hard-coded legacy `UserInfo` token as authentication; it is expired legacy data and is not a valid standalone account system.
- Local prototype: register/sign in to a local profile, store credentials using a password KDF and Android private storage, and clearly label it as device-local.
- Multi-device/persistent accounts require a real backend, database, rate limiting, account recovery strategy, and secure session tokens. The existing stateless Vercel API does not provide these yet.
- Keep game guest mode separate from account registration so local gameplay can be tested independently.

### 4. Main menu and minigames
- Reuse the native UI/resource conventions under `engine-res-main/Media/GUI/UI/`.
- Existing `EnterMiniGameTask` relies on remote token and dispatcher services; it is not an offline minigame selector.
- Each listed minigame must map to a real local game mode/map and server configuration, or be visibly marked unavailable. Never represent a decorative button as a working mode.

### 5. Maps
- The repo contains world-generation and world/chunk source code, but no dedicated checked-in map-pack directory was found.
- Region storage uses Anvil-style \`.mca\` files, but that alone does not prove a full map pack is directly compatible. Trace the server's world setup to find the runtime region directory and required world metadata. Then add user-owned/imported map data in that location and wire it to local server startup.
- A map import must include any required metadata, chunks/region files, resource packs, spawn configuration, and game-mode settings expected by this engine. Do not guess the format from the word “map”.

## Acceptance checklist
- [ ] Android 15 startup succeeds repeatedly.
- [ ] English is selected consistently across native and Android UI.
- [ ] Registration/login errors are handled without crashing.
- [ ] Local guest profile works without official service tokens.
- [ ] Main menu routes to an actual local game mode.
- [ ] Imported map loads, terrain/chunks arrive, and movement works.
- [ ] CI artifact is built from this exact branch/commit and tested on the Moto G86 Power 5G.
