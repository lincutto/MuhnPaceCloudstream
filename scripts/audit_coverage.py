#!/usr/bin/env python3
"""Offline story-coverage audit: catalogue edits vs. the One Pace story map and Muhn Pace releases.

Inputs are dated snapshots in docs/research/coverage plus the reviewed catalogue metadata, so the
audit makes no network requests. Refresh the snapshots to re-run it against current releases.

"Story" episodes are the original anime episodes One Pace keeps. Filler and recaps that One Pace
omits are not treated as missing; episodes a catalogue edit covers beyond that are reported separately.
"""
import argparse
import csv
import glob
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
COVERAGE = ROOT / "docs/research/coverage"
SNAPSHOT = "2026-12-02"
ONE_PACE = COVERAGE / f"onepace-watch-{SNAPSHOT}.json"
MUHN_INDEX = COVERAGE / f"muhn-pace-index-{SNAPSHOT}.json"
MUHN_LIVE = COVERAGE / f"muhn-pace-live-lists-{SNAPSHOT}.json"
SEASON_NAMES = {1: "Enies Lobby", 2: "Post-Enies Lobby", 3: "Thriller Bark", 4: "Sabaody Archipelago",
                5: "Amazon Lily", 6: "Impel Down", 7: "Marineford", 8: "Post-War", 9: "Fish-Man Island",
                11: "Punk Hazard", 12: "Dressrosa", 13: "Zou", 14: "Whole Cake Island", 15: "Reverie",
                16: "Wano", 17: "Egghead"}
WANO_ACTS_1_2, WANO_ACT_3, FISHMAN_ALTERNATE = "QZw3Ejpy", "sF9stHJo", "kuoQYqfR"


def numbers(label):
    """Anime numbers in a label such as '894, 897' or '490–491, Episode of Sabo' (named specials are dropped)."""
    out = []
    for part in label.split(","):
        match = re.fullmatch(r"\s*(\d+)(?:[–-](\d+))?\s*", part)
        if match:
            out.extend(range(int(match[1]), int(match[2] or match[1]) + 1))
    return sorted(set(out))


def label(values):
    values = sorted(set(values))
    if not values:
        return "—"
    groups, first, last = [], values[0], values[0]
    for value in values[1:]:
        if value == last + 1:
            last = value
            continue
        groups.append(f"{first}" if first == last else f"{first}–{last}")
        first = last = value
    groups.append(f"{first}" if first == last else f"{first}–{last}")
    return ", ".join(groups)


def catalogue_edits():
    """Every edit the provider lists, with its project, position and accepted original episodes."""
    edits = []
    act3 = {e["file_id"]: [o["number"] for o in e["originals"]]
            for e in json.loads((ROOT / "metadata/wano-act-3-coverage.json").read_text())["edits"]}
    for path in sorted(glob.glob(str(ROOT / "metadata/phase4b/season-*.json"))):
        for e in json.loads(Path(path).read_text())["entries"]:
            if e["collection_id"] == FISHMAN_ALTERNATE:
                continue  # Hidden duplicate of Fish-Man Island 15.
            season = 16 if e["collection_id"] in (WANO_ACTS_1_2, WANO_ACT_3) else e["season"]
            position = e["edit_number"] if season == 16 else None
            edits.append(dict(season=season, position=position, edit_number=e["edit_number"],
                              collection_id=e["collection_id"], file_id=e["file_id"], project="Muhn Pace",
                              title=e["display_title"].split(" - ")[0],
                              episodes=e["accepted_original_episodes"] or act3.get(e["file_id"], [])))
    for path, project_of in (("docs/research/gap-fill-fan-edits.csv", lambda r: "One Pace"),
                             ("docs/research/egghead-fan-edits.csv", None)):
        with (ROOT / path).open(encoding="utf-8", newline="") as source:
            for r in csv.DictReader(source):
                if r["native_review"] != "verified":
                    continue
                season = int(r.get("season") or 17)
                release = r["release"]
                project = project_of(r) if project_of else (
                    "One Pace" if release.startswith("One Pace") else release.rsplit(" ", 1)[0].rstrip(" 0123456789+"))
                edits.append(dict(season=season, position=int(r.get("position") or r.get("season_17_position")),
                                  edit_number=None, collection_id=r["pixeldrain_list_id"], file_id=r["pixeldrain_file_id"],
                                  project=project, title=release.split(" - ", 1)[-1],
                                  episodes=numbers(r["editor_anime_episodes"])))
    return edits


def audit():
    one_pace = json.loads(ONE_PACE.read_text(encoding="utf-8"))["arcs"]
    index = json.loads(MUHN_INDEX.read_text(encoding="utf-8"))["files"]
    live = json.loads(MUHN_LIVE.read_text(encoding="utf-8"))["collections"]
    gone = {m["file_id"] for c in live.values() for m in c["missing"]}
    edits = catalogue_edits()
    for edit in edits:
        edit["available"] = edit["file_id"] not in gone
    covered = {n for e in edits if e["available"] for n in e["episodes"]}

    arcs = []
    for arc in one_pace:
        story = numbers(arc["anime"])
        mine = [e for e in edits if set(e["episodes"]) & set(story)]
        units = []
        for e in arc["episodes"]:
            eps = numbers(e["anime"])
            have = [n for n in eps if n in covered]
            name = (f"{arc['title']} {e['number']:02}" if isinstance(e.get("number"), int) else e["title"])
            units.append(dict(release=f"One Pace {name}", title=e["title"], anime=e["anime"],
                              state="covered" if eps and len(have) == len(eps) else "partial" if have else "missing",
                              uncovered=label([n for n in eps if n not in covered]),
                              english_dub=e["english_dub_any"], file_id=e["english_dub_1080p"]))
        missing_units = [u for u in units if u["state"] == "missing"]
        partial_units = [u for u in units if u["state"] == "partial"]
        missing = [n for n in story if n not in covered]
        released = {n for e in arc["episodes"] for n in numbers(e["anime"])}
        unedited = [n for n in missing if n not in released]
        arcs.append(dict(
            arc=arc["title"], story_episodes=label(story), story_count=len(story),
            one_pace_edits=len(units), one_pace_dub_edits=sum(1 for u in units if u["english_dub"]),
            catalogue_projects=sorted({e["project"] for e in mine}), catalogue_edits=len(mine),
            unavailable_catalogue_edits=[f"{e['project']} {e['title']} ({e['file_id']})" for e in mine if not e["available"]],
            missing_story=label(missing), missing_count=len(missing), unedited_story=label(unedited),
            missing_one_pace_edits=missing_units, partial_one_pace_edits=partial_units,
            # The catalogue minimum is an English dub of at least 1080p, so lower-quality dubs are not integrable.
            integrable=[u for u in missing_units if "1080p" in u["english_dub"]],
            below_minimum_quality=[u for u in missing_units + partial_units if u["english_dub"] and "1080p" not in u["english_dub"]],
            no_english_dub=[u for u in missing_units if not u["english_dub"]],
            status=("complete" if not missing_units and not unedited else "not included" if not mine else "incomplete")))

    # Consecutive-edit joins inside each listed season.
    joins = []
    ordered = sorted(edits, key=lambda e: (e["season"], e["position"] or e["edit_number"] or 0))
    story_all = {n for arc in one_pace for n in numbers(arc["anime"])}
    for a, b in zip(ordered, ordered[1:]):
        if a["season"] != b["season"] or not a["episodes"] or not b["episodes"]:
            continue
        skipped = [n for n in range(max(a["episodes"]) + 1, min(b["episodes"])) if n in story_all and n not in covered]
        if skipped:
            joins.append(dict(season=SEASON_NAMES[a["season"]], after=f"{a['project']} {a['title']}",
                              before=f"{b['project']} {b['title']}", missing_story=label(skipped)))

    # Overlaps: two available edits claiming the same episode are normal for split episodes; identical sets are not.
    seen, duplicates = {}, []
    for e in edits:
        key = tuple(e["episodes"])
        if key and key in seen and e["available"] and seen[key]["available"] and seen[key]["file_id"] != e["file_id"]:
            duplicates.append(f"{seen[key]['project']} {seen[key]['title']} / {e['project']} {e['title']} ({label(key)})")
        seen.setdefault(key, e)
    extra = sorted({n for e in edits for n in e["episodes"]} - story_all)

    listed = {e["file_id"] for e in edits}
    unincorporated = [dict(name=f["name"], file_id=f["file_id"], pixeldrain_status=f.get("pixeldrain_status", "unchecked"))
                      for f in index if not f["in_catalogue"]]
    extras = [dict(collection=c["title"], **x) for c in live.values() for x in c["unreviewed_extra"]
              if x["file_id"] not in listed and x["file_id"] not in {u["file_id"] for u in unincorporated}]
    def replacement(lost):
        """A live edit of the same story that the provider shows while the lost file is gone."""
        same = [e for e in edits if e["available"] and e["episodes"] == lost["episodes"] and e is not lost]
        return f" — replaced by {same[0]['project']} {same[0]['title']}" if same else " — not replaced"
    return dict(snapshot=SNAPSHOT, catalogue_edits=len(edits),
                catalogue_unavailable=[f"{SEASON_NAMES[e['season']]}: {e['project']} {e['title']} ({e['file_id']}, "
                                       f"{label(e['episodes'])}){replacement(e)}"
                                       for e in edits if not e["available"]],
                arcs=arcs, gaps_between_edits=joins, duplicate_coverage=duplicates,
                non_story_episodes_in_catalogue=label(extra),
                muhn_pace_not_incorporated=unincorporated, unreviewed_live_extras=extras)


def markdown(report):
    out = [f"# Coverage audit ({report['snapshot']})", "",
           "Generated by `scripts/audit_coverage.py` from the dated snapshots in `docs/research/coverage/`. "
           "Story episodes are the original anime episodes One Pace keeps; filler and recaps it omits are not counted as missing.", "",
           "## Arc coverage", "",
           "Status is judged per One Pace edit: *complete* means every One Pace story unit has an available catalogue edit "
           "covering all of its episodes; *partial* units (catalogue cut claims only some of the episodes) are listed but are "
           "usually the same story cut under a narrower episode mapping.", "",
           "| Arc | Story episodes | Catalogue project(s) | Status | One Pace edits missing | 1080p English dub available for missing edits | Partial units | Story episodes no project has edited |",
           "| --- | --- | --- | --- | --- | --- | --- | --- |"]
    for a in report["arcs"]:
        def short(u):
            return u["release"].rsplit(" ", 1)[-1] if u["release"].rsplit(" ", 1)[-1].isdigit() else u["title"]
        missing = ", ".join(f"{short(u)} ({u['anime']})" for u in a["missing_one_pace_edits"]) or "—"
        dub = "; ".join(f"{short(u)}: {'/'.join(u['english_dub'])}" for u in a["integrable"]) or "—"
        if a["below_minimum_quality"]:
            dub += ("<br>Below 1080p, excluded: " + ", ".join(
                f"{short(u)} ({'/'.join(u['english_dub'])})" for u in a["below_minimum_quality"]))
        if a["no_english_dub"]:
            dub += f"<br>No English dub: {', '.join(short(u) for u in a['no_english_dub'])}"
        partial = ", ".join(f"{short(u)} (unclaimed {u['uncovered']})" for u in a["partial_one_pace_edits"]) or "—"
        out.append(f"| {a['arc']} | {a['story_episodes']} | {', '.join(a['catalogue_projects']) or '—'} | {a['status']} | "
                   f"{missing} | {dub} | {partial} | {a['unedited_story']} |")
    out += ["", "## Gaps between consecutive catalogue edits", ""]
    out += [f"- **{g['season']}**: {g['after']} → {g['before']}: missing {g['missing_story']}" for g in report["gaps_between_edits"]] or ["- None"]
    out += ["", "## Catalogue edits no longer on Pixeldrain", ""]
    out += [f"- {x}" for x in report["catalogue_unavailable"]] or ["- None"]
    out += ["", "## Muhn Pace releases not in the catalogue", ""]
    out += [f"- {u['name']} (`{u['file_id']}`): {u['pixeldrain_status']}" for u in report["muhn_pace_not_incorporated"]] or ["- None"]
    out += ["", "## Duplicate coverage", ""]
    out += [f"- {d}" for d in report["duplicate_coverage"]] or ["- None (episodes shared across consecutive edits are split episodes, not duplicates)"]
    out += ["", f"Non-story episodes inside catalogue edits: {report['non_story_episodes_in_catalogue']}", ""]
    return "\n".join(out)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--json", type=Path, default=COVERAGE / f"coverage-audit-{SNAPSHOT}.json")
    parser.add_argument("--markdown", type=Path, default=ROOT / "docs/COVERAGE_AUDIT_TABLES.md")
    args = parser.parse_args()
    report = audit()
    args.json.write_text(json.dumps(report, indent=1, ensure_ascii=False) + "\n", encoding="utf-8")
    args.markdown.write_text(markdown(report), encoding="utf-8")
    units = sum(len(a["missing_one_pace_edits"]) for a in report["arcs"])
    dub = sum(len(a["integrable"]) for a in report["arcs"])
    print(f"{report['catalogue_edits']} catalogue edits; {units} One Pace story units without an available edit, "
          f"{dub} of them with a 1080p English dub.")


if __name__ == "__main__":
    main()
