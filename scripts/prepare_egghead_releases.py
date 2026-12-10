"""Embed the reviewed release rows in the extension DEX. Browsing needs no metadata service."""
import csv
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
REVIEW = ROOT / "docs/research/egghead-fan-edits.csv"
# One Pace edits that fill stories Muhn Pace never released (Reverie, Wano 01-04).
GAP_REVIEW = ROOT / "docs/research/gap-fill-fan-edits.csv"
GAP_MANIFEST = ROOT / "assets/expansion/manifest.json"
# Seasons a gap-fill edit may occupy. Legacy Muhn Pace seasons 1-14 are never written here.
# Every catalogue file must be an English dub of at least this height.
MIN_VIDEO_HEIGHT = 1080
# Owner decision: no story gap may stay open when the only English dub is 720p. These nine One Pace Wano edits
# have no 1080p English dub anywhere, so they are the only reviewed files allowed below the minimum.
BELOW_MINIMUM_EXCEPTIONS = frozenset(f"16/{n}" for n in range(31, 40))
GAP_SEASONS = {9: "Fishman Island", 15: "Reverie", 16: "Wano"}
ANIME_TITLES = ROOT / "metadata/egghead-original-anime-titles.csv"
WANO_REVIEW = ROOT / "metadata/wano-act-3-coverage.json"
WANO_BASELINE = ROOT / "metadata/phase4b/season-16.json"
COLLECTION_TYPES = {"nKaeVsMp": "ONE_PACE", "ef1wn8dY": "COMMUNITY_EDIT", "Cp4KrdKb": "ONE_PACE", "NADiYYhV": "ONE_PACE", "5Z489ko1": "ONE_PACE"}


def kotlin_string(text):
    return json.dumps(text, ensure_ascii=False).replace("$", "\\$")


def anime_episodes(label):
    numbers = []
    for part in label.split(", "):
        match = re.fullmatch(r"([1-9][0-9]*)(?:–([1-9][0-9]*))?", part)
        if not match:
            raise ValueError(f"Invalid anime coverage: {label}")
        first = int(match[1])
        last = int(match[2] or first)
        if last < first:
            raise ValueError(f"Reversed anime range: {label}")
        numbers.extend(range(first, last + 1))
    if not numbers or numbers != sorted(set(numbers)):
        raise ValueError(f"Invalid anime coverage: {label}")
    return ", ".join(map(str, numbers))


def wano_coverage():
    review = json.loads(WANO_REVIEW.read_text(encoding="utf-8"))
    baseline = json.loads(WANO_BASELINE.read_text(encoding="utf-8"))["entries"]
    sources = {(e["collection_id"], e["file_id"], e["source_sha256"], e["edit_number"]) for e in baseline}
    seen = set()
    rows = []
    for edit in review["edits"]:
        file_id, digest = edit["file_id"], edit["sha256"]
        if (review["collection_id"], file_id, digest, edit["muhn_edit"]) not in sources or file_id in seen:
            raise ValueError(f"Unmatched or duplicate Wano source {file_id}")
        seen.add(file_id)
        numbers = [original["number"] for original in edit["originals"]]
        if not numbers or numbers != sorted(set(numbers)) or any(n <= 0 for n in numbers):
            raise ValueError(f"Invalid reviewed Wano coverage for {file_id}")
        rows.append(f'    ("{file_id}" to "{digest}") to listOf({", ".join(map(str, numbers))}),\n')
    return "internal val reviewedWanoCoverage = mapOf(\n" + "".join(rows) + ")\n"


def gap_fill_releases(seen_files):
    """Embed reviewed One Pace gap fills. Every row needs its own still from the expansion manifest."""
    stills = {image["file_id"]: image for image in json.loads(GAP_MANIFEST.read_text(encoding="utf-8"))["images"]}
    entries, keys = [], set()
    with GAP_REVIEW.open(encoding="utf-8", newline="") as source:
        for row in csv.DictReader(source):
            if row["native_review"] != "verified":
                continue
            season, slot = int(row["season"]), int(row["position"])
            file_id, digest = row["pixeldrain_file_id"], row["published_sha256"]
            synopsis, height = row["synopsis"].strip(), int(row["video_height"])
            commit = row["artwork_commit"]
            key = f"{season}/{slot}"
            if (GAP_SEASONS.get(season) != row["arc"] or slot <= 0 or key in keys or file_id in seen_files
                    or not re.fullmatch(r"[A-Za-z0-9_-]{1,64}", file_id) or not re.fullmatch(r"[a-f0-9]{64}", digest)
                    or not re.fullmatch(r"[a-f0-9]{40}", commit) or not synopsis or (height < MIN_VIDEO_HEIGHT and key not in BELOW_MINIMUM_EXCEPTIONS) or "[En Dub]" not in row["filename"]
                    or stills.get(file_id, {}).get("file") != f"assets/expansion/episodes/{file_id}.jpg"):
                raise ValueError(f"Incomplete or duplicate reviewed gap fill at {key}")
            keys.add(key)
            seen_files.add(file_id)
            kind = COLLECTION_TYPES[row["pixeldrain_list_id"]]
            numbers = anime_episodes(row["editor_anime_episodes"])
            entries.append(f'    "{key}" to EggheadRelease(\n'
                           f'        ApprovedFile(SourceType.{kind}, "{file_id}", "{digest}",\n'
                           f'            setOf("en"), listOf({numbers}), {height}),\n'
                           f'        {kotlin_string(row["release"])}, {kotlin_string(synopsis)},\n'
                           f'        gapFillArtwork("{commit}"),\n    ),\n')
    return "internal val reviewedGapFillReleases = mapOf<String, EggheadRelease>(\n" + "".join(entries) + ")\n"


def generate(target):
    titles = {}
    with ANIME_TITLES.open(encoding="utf-8", newline="") as source:
        for row in csv.DictReader(source):
            number = int(row["number"])
            title = row["title"].strip()
            if number <= 0 or number in titles or not title or not row["source_url"].startswith("https://"):
                raise ValueError(f"Missing or duplicate anime title evidence for {number}")
            titles[number] = title
    entries = []
    slots, files = set(), set()
    with REVIEW.open(encoding="utf-8", newline="") as source:
        for row in csv.DictReader(source):
            if row["native_review"] != "verified":
                continue
            slot = int(row["season_17_position"])
            file_id = row["pixeldrain_file_id"]
            digest = row["published_sha256"]
            synopsis = row["synopsis"].strip()
            height = int(row["video_height"])
            if (height < MIN_VIDEO_HEIGHT or slot <= 0 or slot in slots or file_id in files or not re.fullmatch(r"[A-Za-z0-9_-]{1,64}", file_id)
                    or not re.fullmatch(r"[a-f0-9]{64}", digest) or not synopsis):
                raise ValueError(f"Incomplete or duplicate reviewed release at Egghead {slot}")
            slots.add(slot)
            files.add(file_id)
            kind = COLLECTION_TYPES[row["pixeldrain_list_id"]]
            numbers = anime_episodes(row["editor_anime_episodes"])
            entries.append(f'    "17/{slot}" to EggheadRelease(\n'
                           f'        ApprovedFile(SourceType.{kind}, "{file_id}", "{digest}",\n'
                           f'            setOf("en"), listOf({numbers}), {height}),\n'
                           f'        {kotlin_string(row["release"])}, {kotlin_string(synopsis)},\n    ),\n')
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text("package com.muhnpacedirect.egghead\n\n"
                      "internal val reviewedEggheadReleases = mapOf<String, EggheadRelease>(\n"
                      + "".join(entries) + ")\n\n"
                      + "internal val eggheadAnimeTitles = mapOf(\n"
                      + "".join(f"    {n} to {kotlin_string(t)},\n" for n, t in titles.items())
                      + ")\n\n" + wano_coverage() + "\n" + gap_fill_releases(files), encoding="utf-8")


if __name__ == "__main__":
    generate(Path(sys.argv[1]))
