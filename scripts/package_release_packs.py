#!/usr/bin/env python3
"""Package per-resort 3D map packs into .zip archives and generate packs_manifest.json
for hosting on GitHub Releases (cheanlee0321/3d_ski_resort_map_android-releases).

Usage:
    python scripts/package_release_packs.py --tag maps-v1
"""

from __future__ import annotations

import argparse
import hashlib
import json
import sys
import zipfile
from pathlib import Path

DEFAULT_GITHUB_REPO = "cheanlee0321/3d_ski_resort_map_android-releases"


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        while chunk := f.read(1024 * 1024):
            h.update(chunk)
    return h.hexdigest()


def zip_pack_dir(pack_dir: Path, out_zip: Path) -> int:
    file_count = 0
    with zipfile.ZipFile(out_zip, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=6) as zf:
        for item in sorted(pack_dir.rglob("*")):
            if not item.is_file():
                continue
            if item.name.endswith(".map"):
                continue
            arcname = item.relative_to(pack_dir).as_posix()
            zf.write(item, arcname)
            file_count += 1
    return file_count


def main() -> int:
    parser = argparse.ArgumentParser(description="Package ski resort packs into .zip files + packs_manifest.json.")
    parser.add_argument("--tag", default="maps-v1", help="GitHub Release tag name (default: maps-v1)")
    parser.add_argument("--repo", default=DEFAULT_GITHUB_REPO, help="GitHub owner/repo")
    parser.add_argument(
        "--out",
        default=None,
        help="Output directory (default: <android_root>/build/release_packs)",
    )
    args = parser.parse_args()

    android_root = Path(__file__).resolve().parent.parent
    web_root = android_root.parent / "3d_ski_resort_map_web"
    packs_src = web_root / "public" / "packs"
    if not packs_src.is_dir():
        print(f"ERROR: Packs source directory not found: {packs_src}", file=sys.stderr)
        return 1

    catalog_path = web_root / "src" / "data" / "resortsCatalog.json"
    valid_ids: set[str] | None = None
    if catalog_path.is_file():
        catalog_data = json.loads(catalog_path.read_text(encoding="utf-8"))
        resorts = catalog_data.get("resorts", catalog_data) if isinstance(catalog_data, dict) else catalog_data
        valid_ids = {str(r["id"]) for r in resorts if isinstance(r, dict) and r.get("id")}

    out_dir = Path(args.out) if args.out else (android_root / "build" / "release_packs")
    out_dir.mkdir(parents=True, exist_ok=True)

    base_url = f"https://github.com/{args.repo}/releases/download/{args.tag}/"
    packs_meta: dict[str, dict[str, object]] = {}
    total_zip_bytes = 0

    all_pack_dirs = sorted(p for p in packs_src.iterdir() if p.is_dir())
    if valid_ids is not None:
        pack_dirs = [p for p in all_pack_dirs if p.name in valid_ids]
        skipped = [p.name for p in all_pack_dirs if p.name not in valid_ids]
        if skipped:
            print(f"[package_release_packs] Skipping non-catalog pack dirs: {', '.join(skipped)}")
    else:
        pack_dirs = all_pack_dirs

    active_names = {p.name for p in pack_dirs}
    for stale_zip in sorted(out_dir.glob("*.zip")):
        if stale_zip.stem not in active_names:
            stale_zip.unlink()
            print(f"[package_release_packs] Removed stale archive: {stale_zip.name}")

    print(f"[package_release_packs] Found {len(pack_dirs)} packs in {packs_src}")
    print(f"[package_release_packs] Output directory: {out_dir}")

    for idx, pack_dir in enumerate(pack_dirs, start=1):
        resort_id = pack_dir.name
        zip_name = f"{resort_id}.zip"
        zip_path = out_dir / zip_name
        file_count = zip_pack_dir(pack_dir, zip_path)
        size_bytes = zip_path.stat().st_size
        digest = sha256_file(zip_path)
        total_zip_bytes += size_bytes
        packs_meta[resort_id] = {
            "file": zip_name,
            "sizeBytes": size_bytes,
            "sha256": digest,
        }
        if idx % 20 == 0 or idx == len(pack_dirs):
            print(f"  [{idx}/{len(pack_dirs)}] {zip_name}: {size_bytes / (1024 * 1024):.2f} MiB ({file_count} files)")

    manifest = {
        "schemaVersion": 1,
        "tag": args.tag,
        "baseUrl": base_url,
        "totalPacks": len(packs_meta),
        "packs": packs_meta,
    }
    manifest_path = out_dir / "packs_manifest.json"
    manifest_path.write_text(json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8")

    print(f"[package_release_packs] Done! Total archive size: {total_zip_bytes / (1024 * 1024):.2f} MiB")
    print(f"[package_release_packs] Manifest written to: {manifest_path}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
