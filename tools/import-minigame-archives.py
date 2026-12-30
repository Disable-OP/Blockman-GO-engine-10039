#!/usr/bin/env python3
"""Stage nested Blockman GO game ZIPs for local Android builds.

The archive payloads are intentionally not committed to Git. This tool accepts
the user-supplied outer ZIPs and extracts:
  * appres-*.zip -> app/src/main/assets/resources/ (engine resource tree)
  * g#### game ZIPs -> app/src/main/assets/minigames/<game-id>/<variant>/

By default, existing files are preserved. Use --overwrite only after making a
backup. This stages source data; it does not make server-side game rules
compatible with the standalone local server automatically.
"""
from __future__ import annotations

import argparse
import io
import re
import sys
import zipfile
from pathlib import Path, PurePosixPath

REPO = Path(__file__).resolve().parents[1]
APP_ASSETS = REPO / "engine-main/client/Shells/Android/Blockmango/app/src/main/assets"
GAME_ID = re.compile(r"(g\d+)", re.IGNORECASE)


def safe_target(root: Path, name: str) -> Path:
    posix = PurePosixPath(name.replace("\\", "/"))
    if posix.is_absolute() or any(part in ("..", "") for part in posix.parts):
        raise ValueError(f"Unsafe archive path: {name!r}")
    target = root.joinpath(*posix.parts)
    if root.resolve() not in target.resolve().parents and target.resolve() != root.resolve():
        raise ValueError(f"Archive path escapes destination: {name!r}")
    return target


def write_zip_contents(data: bytes, destination: Path, overwrite: bool) -> tuple[int, int]:
    written = 0
    skipped = 0
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        for member in archive.infolist():
            if member.is_dir():
                continue
            target = safe_target(destination, member.filename)
            if target.exists() and not overwrite:
                skipped += 1
                continue
            target.parent.mkdir(parents=True, exist_ok=True)
            with archive.open(member) as source, target.open("wb") as output:
                while True:
                    chunk = source.read(1024 * 1024)
                    if not chunk:
                        break
                    output.write(chunk)
            written += 1
    return written, skipped


def process_archive_bytes(data: bytes, archive_name: str, root: Path,
                          overwrite: bool, totals: dict[str, int]) -> None:
    try:
        with zipfile.ZipFile(io.BytesIO(data)) as archive:
            members = archive.infolist()
            if archive_name.lower().startswith("appres-"):
                written, skipped = write_zip_contents(data, APP_ASSETS / "resources", overwrite)
                totals["appres_written"] += written
                totals["skipped"] += skipped
                print(f"[appres] {archive_name}: wrote {written}, preserved {skipped}")
                return

            match = GAME_ID.search(archive_name)
            # A package with config.yml/map.yml/Lua payload is a game bundle.
            names = [m.filename.replace("\\", "/").lower() for m in members]
            # Configs are sometimes nested one or two directories deep inside
            # the package. Match basenames, not only archive-root paths.
            basenames = {PurePosixPath(n).name for n in names}
            looks_like_game = (
                "config.yml" in basenames
                or "map.yml" in basenames
                or any("/lua/" in f"/{n}" or n.startswith("lua/") for n in names)
            )
            if match and looks_like_game:
                game_id = match.group(1).lower()
                variant = Path(archive_name).stem.replace(" ", "_")
                destination = APP_ASSETS / "minigames" / game_id / variant
                written, skipped = write_zip_contents(data, destination, overwrite)
                totals["game_written"] += written
                totals["skipped"] += skipped
                print(f"[game {game_id}] {archive_name}: wrote {written}, preserved {skipped}")
                return

            # This is an outer wrapper ZIP. Recurse only into nested ZIP members.
            nested = [m for m in members if m.filename.lower().endswith(".zip")]
            if not nested:
                totals["ignored"] += 1
                print(f"[skip] {archive_name}: no recognized nested game/appres ZIP")
                return
            for member in nested:
                process_archive_bytes(archive.read(member), Path(member.filename).name,
                                      root, overwrite, totals)
    except zipfile.BadZipFile:
        totals["bad_zip"] += 1
        print(f"[bad zip] {archive_name}", file=sys.stderr)


def main() -> int:
    global APP_ASSETS
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--bedwars", type=Path, help="BedwarsAll.zip")
    parser.add_argument("--skyblock", type=Path, help="SkyBlockAll.zip")
    parser.add_argument("--jailbreak", type=Path, help="g1014 Jail Break.zip")
    parser.add_argument("--extra", action="append", type=Path, default=[],
                        help="additional ZIP from the Archive.org item; may be repeated")
    parser.add_argument("--destination", type=Path, default=APP_ASSETS,
                        help="assets root (default: Android app assets)")
    parser.add_argument("--overwrite", action="store_true",
                        help="overwrite files already present in destination")
    args = parser.parse_args()
    APP_ASSETS = args.destination.resolve()

    supplied = [(label, path) for label, path in (
        ("BedWars", args.bedwars), ("SkyBlock", args.skyblock), ("Jail Break", args.jailbreak)
    ) if path is not None]
    supplied.extend((path.name, path) for path in args.extra)
    # A wrapper and its individual ZIPs may both be present in Archive.org.
    # De-duplicate identical local paths while preserving the original order.
    seen_paths = set()
    supplied = [(label, path) for label, path in supplied
                if not (str(path.resolve()) in seen_paths or seen_paths.add(str(path.resolve())))]
    if not supplied:
        parser.error("supply at least one of --bedwars, --skyblock, or --jailbreak")

    totals = {"appres_written": 0, "game_written": 0, "skipped": 0, "ignored": 0, "bad_zip": 0}
    for label, path in supplied:
        if not path.is_file():
            parser.error(f"{label} archive not found: {path}")
        print(f"\n== {label}: {path} ==")
        process_archive_bytes(path.read_bytes(), path.name, REPO, args.overwrite, totals)

    print("\nSummary:", ", ".join(f"{key}={value}" for key, value in totals.items()))
    print("NOTE: extraction stages files only; native server/game-mode compatibility still needs testing.")
    return 1 if totals["bad_zip"] else 0


if __name__ == "__main__":
    raise SystemExit(main())
