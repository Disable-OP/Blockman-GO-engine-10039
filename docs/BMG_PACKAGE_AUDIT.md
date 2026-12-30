# BMG package audit

The supplied ZIP passed integrity validation and contains 21,589 entries.

- `assets/`: 16,824 files, about 740 MB uncompressed.
- `res/`: 4,064 files, about 14 MB uncompressed.
- `lib/arm64-v8a/`: 12 native `.so` libraries, about 79.5 MB uncompressed.
- Useful engine UI paths include `assets/resources/Media/GUI/UI/Main.json`, `LoadingPage.json`, and `Menu.json`.
- `assets/game_list.json` exists. No folder literally named `minigame` was found; presence of game scripts/resources does not prove all modes run offline.
- Discord paths identified: `assets/bm/discord_logo.png`, `res/mipmap-xhdpi-v4/ic_help_discord.png`, and `res/mipmap-xhdpi-v4/ic_share_discord.png`.

ARM64 libraries include `libBlockMan.so`, `libBlockManv2.so`, `libBlockManv3.so`, `libClothesPreview.so`, `libRongIMLib.so`, `libc++_shared.so`, `libfmod.so`, `libpush.so`, `libsqlite.so`, `libtencentloc.so`, `libtersafe2.so`, and `libtprt.so`.

Run `tools/import-bmg-packages.ps1` from the repository root with the ZIP path. It copies assets to the Android app assets folder, native libraries to the configured `libs/` folder, and extracted Android `res/` into `app/src/main/bmg-import/res/` for selective review. The decoded Android resources are staged separately because merging them directly into the app can create duplicate resources or missing-reference errors. Paths containing `discord` are excluded. The script only copies locally; it does not commit or publish extracted files.

**Important:** this repository is public. Do not commit or publish proprietary assets/libraries extracted from a third-party game unless you have permission to redistribute them.

## Build wiring

The Android Gradle source set explicitly includes `app/src/main/assets/`, the optional staged `app/src/main/bmg-import/res/` overlay plus `app/src/main/res/`, and `app/libs/` as the JNI library source. Thus imported engine assets, reviewed Android resources, and ABI-specific native libraries are visible to the Android build. Copying resources alone does not make backend-dependent minigames work offline; Gradle build output and device testing are still required to resolve resource conflicts and runtime dependencies. Do not redistribute proprietary extracted package contents without permission.
