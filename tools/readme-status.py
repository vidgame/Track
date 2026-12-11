#!/usr/bin/env python3
"""Écrit les badges de statut du README (format « endpoint » de shields.io).

Les releases Android (tag `v1.2`, APK joint) et celles de l'application PC (tag `pc-v2.0.0`) partagent le dépôt :
chaque plateforme a ses propres badges, calculés sur ses seules releases. Lancé par le workflow « Statut README »,
qui publie les fichiers sur la branche `statut`.

Usage : GITHUB_TOKEN=… GITHUB_REPOSITORY=owner/repo python3 tools/readme-status.py dossier-de-sortie
"""
import json
import os
import re
import sys
import urllib.request
from datetime import datetime
from pathlib import Path
from zoneinfo import ZoneInfo

PC_PREFIX = "pc-"
MONTHS = ["janv.", "févr.", "mars", "avr.", "mai", "juin", "juil.", "août", "sept.", "oct.", "nov.", "déc."]
GREEN, BLUE, GREY = "2ea44f", "1f6feb", "lightgrey"


def fetch_releases(repo: str, token: str) -> list[dict]:
    releases, page = [], 1
    while True:
        request = urllib.request.Request(
            f"https://api.github.com/repos/{repo}/releases?per_page=100&page={page}",
            headers={"Accept": "application/vnd.github+json", "Authorization": f"Bearer {token}",
                     "X-GitHub-Api-Version": "2022-11-28"})
        with urllib.request.urlopen(request, timeout=30) as response:
            batch = json.load(response)
        releases += batch
        if len(batch) < 100:
            return releases
        page += 1


def version_key(tag: str) -> tuple:
    numbers = re.search(r"\d+(?:\.\d+)*", tag)
    return tuple(int(n) for n in numbers.group().split(".")) if numbers else ()


def french_date(iso: str) -> str:
    day = datetime.fromisoformat(iso.replace("Z", "+00:00")).astimezone(ZoneInfo("Europe/Brussels"))
    return f"{day.day} {MONTHS[day.month - 1]} {day.year}"


def badge(message: str, color: str) -> dict:
    return {"schemaVersion": 1, "label": "", "message": message, "color": color}


def platform_badges(releases: list[dict], is_asset, color: str) -> dict:
    published = [r for r in releases if not r["draft"] and not r["prerelease"]]
    downloads = sum(a["download_count"] for r in published for a in r["assets"] if is_asset(a["name"]))
    if not published:
        return {"version": badge("pas encore publiée", GREY), "date": badge("—", GREY), "downloads": badge("—", GREY)}
    latest = max(published, key=lambda r: (version_key(r["tag_name"]), r["published_at"]))
    version = latest["tag_name"].removeprefix(PC_PREFIX)
    return {
        "version": badge(version if version.lower().startswith("v") else f"v{version}", color),
        "date": badge(french_date(latest["published_at"]), color),
        "downloads": badge(str(downloads), color),
    }


def main() -> None:
    releases = fetch_releases(os.environ["GITHUB_REPOSITORY"], os.environ["GITHUB_TOKEN"])
    desktop = [r for r in releases if r["tag_name"].lower().startswith(PC_PREFIX)]
    android = [r for r in releases if not r["tag_name"].lower().startswith(PC_PREFIX)
               and any(a["name"].lower().endswith(".apk") for a in r["assets"])]
    out = Path(sys.argv[1])
    out.mkdir(parents=True, exist_ok=True)
    for platform, items, is_asset, color in (
            ("android", android, lambda name: name.lower().endswith(".apk"), GREEN),
            ("pc", desktop, lambda name: True, BLUE)):
        for kind, data in platform_badges(items, is_asset, color).items():
            (out / f"{platform}-{kind}.json").write_text(json.dumps(data, ensure_ascii=False) + "\n", encoding="utf-8")
            print(f"{platform}-{kind}: {data['message']}")


if __name__ == "__main__":
    main()
