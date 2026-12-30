# Initial Engineering Audit — 2026-12-21

Scope: ARM64 Android startup, local server lifecycle, multiplayer, mini-game integration, build/release hygiene.

## Verified from repository source

- The project describes itself as M1 in progress; README and ROADMAP explicitly say real-device launch/rendering has not yet been verified.
- The current Android app loads `gnustl_shared` and `BlockMan` in `EchoesRenderer` static initialization. The APK previously produced contains ARM64 `libBlockMan.so`, `libGameServer.so`, and `libgnustl_shared.so`; packaging success alone does not establish runtime compatibility.
- `EchoesGLSurfaceView.LOCAL_MODE` is hard-coded true. Its path starts an in-process server and skips `EnterMiniGameTask`/remote matchmaking. Therefore the current local mode does not prove official online multiplayer works.
- `ServerService.startInProcess` loads `GameServer` and calls native JNI methods. The Android test workflow's last run was cancelled and produced no artifacts, so it has not validated server startup or gameplay.
- The Android app still contains Retrofit API endpoints and hard-coded legacy service URLs for remote mini-game dispatch. Their current availability and compatibility have not been verified.
- The repository README says licensing for `engine-main/` and `engine-res-main/` is TBD and the repository is private/non-distributable until resolved. Do not import official Blockman GO game modes/assets or redistribute them without clear permission/licensing.
- The Android Gradle file references a checked-in signing keystore and hard-coded signing credentials. Treat these credentials as exposed: rotate/remove them and use GitHub Actions secrets before producing distributable builds. Do not repeat credentials in logs or documentation.

## Confirmed gaps / risks

1. **Startup crash unresolved:** no AndroidRuntime exception or native tombstone from the Moto G86 Power has been collected. Do not guess at a code fix before the crash signature is known.
2. **ARM64 runtime not validated:** native libraries package, but ABI compatibility, JNI symbol resolution, GLES initialization, assets/resource copying, and server startup need runtime evidence.
3. **Multiplayer status unproven:** current documented architecture runs a single-player server on loopback `127.0.0.1:19130`. That cannot accept other devices over Wi-Fi as currently described. LAN or internet multiplayer requires explicit listen-server/network design, discovery, security, and testing.
4. **Official mini-game parity absent/unproven:** repository search only confirms legacy mini-game API client code and custom world-generation work; it does not prove a catalog of playable modes comparable to the official game.
5. **CI gap:** build success is not a launch test. The Redroid test run was cancelled; a reproducible smoke test should capture logcat/tombstones and assert the process remains alive.
6. **Release hygiene:** licensing must be clarified and signing secrets must be rotated before distribution.

## Work plan (ordered by dependencies)

- P0: Capture the exact startup exception/native crash on Android 15; make crash logs available as a CI artifact.
- P1: Fix only the confirmed crash cause, rebuild ARM64, run a launch smoke test, then validate world render and local server readiness.
- P2: Audit JNI/library dependencies, resource-copy paths, Android lifecycle, and Android 15 storage/permission assumptions.
- P3: Test local world generation, chunk requests, block updates, save/load, and stability.
- P4: Audit online APIs and server availability without assuming legacy endpoints still work; define the intended multiplayer mode (LAN, self-hosted internet, or official service) before implementing networking.
- P5: Add original/licensed mini-game modes on top of a verified game-mode API; do not copy proprietary official assets or code without permission.
- P6: Add regression tests, CI crash artifacts, performance/memory checks, and safe release signing.

## Status

This audit is a source review, not a claim that the APK is fixed. No runtime crash signature has been obtained yet. The branch should remain isolated until each fix has evidence and passes a build/test.
