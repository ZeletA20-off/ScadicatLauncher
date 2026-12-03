#!/usr/bin/env python3
"""Create Scadicat's per-mod manifest and copies changed JARs for a GitHub Release."""
from __future__ import annotations
import hashlib
import json
import shutil
import sys
from pathlib import Path
from urllib.parse import quote

OWNER_REPO = "ZeletA20-off/NeoScadiForge"
RELEASE_TAG = "scadicat-mods"
DEFAULT_MODS_DIR = Path(r"C:\scadicat\mods")
SCRIPT_DIR = Path(__file__).resolve().parent
PROJECT_DIR = SCRIPT_DIR.parent if SCRIPT_DIR.name.lower() == "tools" else SCRIPT_DIR
MANIFEST_PATH = PROJECT_DIR / "modpack" / "manifest.json"
ASSETS_DIR = PROJECT_DIR / "release-assets"
EXCLUDE_PATH = PROJECT_DIR / "exclude-mods.txt"


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def read_exclusions() -> set[str]:
    if not EXCLUDE_PATH.is_file():
        return set()
    return {
        line.strip().lower()
        for line in EXCLUDE_PATH.read_text(encoding="utf-8-sig").splitlines()
        if line.strip() and not line.lstrip().startswith("#")
    }


def main() -> int:
    mods_dir = Path(sys.argv[1]) if len(sys.argv) > 1 else DEFAULT_MODS_DIR
    if not mods_dir.is_dir():
        print(f"Не найдена папка модов: {mods_dir}")
        print(r"Запуск: py tools\generate_mod_manifest.py C:\scadicat\mods")
        return 1

    excluded = read_exclusions()
    jars = sorted(p for p in mods_dir.rglob("*.jar") if p.is_file())
    jars = [p for p in jars if p.name.lower() not in excluded and p.relative_to(mods_dir).as_posix().lower() not in excluded]
    if not jars:
        print(f"Не найдено JAR-файлов для публикации в: {mods_dir}")
        return 1

    old_hashes: dict[str, str] = {}
    if MANIFEST_PATH.is_file():
        try:
            old = json.loads(MANIFEST_PATH.read_text(encoding="utf-8"))
            for item in old.get("files", []):
                if isinstance(item, dict) and item.get("path") and item.get("sha256"):
                    old_hashes[str(item["path"]).lower()] = str(item["sha256"]).lower()
        except Exception as exc:
            print(f"Старый manifest.json не прочитан; все моды будут подготовлены заново: {exc}")

    if ASSETS_DIR.exists():
        shutil.rmtree(ASSETS_DIR)
    ASSETS_DIR.mkdir(parents=True, exist_ok=True)
    MANIFEST_PATH.parent.mkdir(parents=True, exist_ok=True)

    files = []
    changed_count = 0
    for jar in jars:
        relative_path = jar.relative_to(mods_dir).as_posix()
        digest = sha256_file(jar)
        size = jar.stat().st_size
        asset_name = f"{digest}--{jar.name}"
        url = f"https://github.com/{OWNER_REPO}/releases/download/{RELEASE_TAG}/{quote(asset_name, safe='')}"
        files.append({"path": relative_path, "url": url, "sha256": digest, "size": size})

        if old_hashes.get(relative_path.lower()) != digest:
            shutil.copy2(jar, ASSETS_DIR / asset_name)
            changed_count += 1
            print(f"Новый/изменённый мод: {relative_path}")
            print(f"  Файл для Release: {asset_name}")

    manifest = {"schema": 1, "files": files}
    MANIFEST_PATH.write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    print()
    print(f"Создан: {MANIFEST_PATH}")
    print(f"Модов в manifest: {len(files)}")
    print(f"Новых/изменённых JAR: {changed_count}")
    print(f"Файлы для загрузки в Release: {ASSETS_DIR}")
    print("Загружай только файлы из release-assets в Release с тегом scadicat-mods.")
    print("Затем опубликуй modpack/manifest.json в ветке main репозитория NeoScadiForge.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())