# Story coverage audit — 2 December 2026

This audit compares the catalogue with One Pace's published story map and Muhn Pace's releases. The full per-arc tables are in [`COVERAGE_AUDIT_TABLES.md`](COVERAGE_AUDIT_TABLES.md) and the machine-readable result is in [`research/coverage/coverage-audit-2026-12-02.json`](research/coverage/coverage-audit-2026-12-02.json). Both come from `scripts/audit_coverage.py`.

## Method and sources

| Source | Used for | Snapshot |
| --- | --- | --- |
| [onepace.net/en/watch](https://onepace.net/en/watch) | Story episodes per arc, One Pace edit ranges, English-dub availability, Pixeldrain file ids | `research/coverage/onepace-watch-2026-12-02.json` |
| [Muhn Pace Stremio index](https://github.com/Denperidge/stremio-muhn-pace-addon/blob/b47f29574326ce5a05168ddfba5b210f579527ac/data/links.json) | Every published Muhn Pace file | `research/coverage/muhn-pace-index-2026-12-02.json` |
| Pixeldrain list and file APIs | Live status of catalogue lists and of files absent from them | `research/coverage/muhn-pace-live-lists-2026-12-02.json` |
| Reviewed catalogue metadata | What the extension lists (`metadata/phase4b`, `metadata/wano-act-3-coverage.json` and both release CSVs) | in repository |

*Story episodes* are the original episodes that One Pace keeps. Filler and recaps that One Pace leaves out are not counted as missing. Examples are 895–896 and 907 in Wano and 279–283 in Enies Lobby. Coverage is judged per One Pace edit. A *partial* unit means a catalogue edit is the same story cut but claims only some of that unit's episode numbers. For example, Muhn Pace Enies Lobby 15 claims 290 and 293, while One Pace lists 290–293.

Muhn Pace is a complement to One Pace, not a replacement. Its Pixeldrain lists contain a file named *"For more Dub on this arc use One Pace"*, and it releases dubs mainly where One Pace had none. One Pace is therefore the natural first alternative wherever Muhn Pace has nothing.

## Phase 1: episodes 878–899

| Original episodes | Before this change | Muhn Pace | One Pace English dub | Result |
| --- | --- | --- | --- | --- |
| 878–889 (Reverie) | Not in catalogue | No release in index or lists | Reverie 01–03, 1080p | **Added**, season 15 *Reverie Arc* |
| 890–899 (Wano 01–04) | Not in catalogue; the Wano list starts at Muhn Pace Wano 05 (900–902) | No release in index or lists | Wano 01–04, 1080p | **Added**, Wano positions 1–4 |
| 895–896 | — | — | Omitted by One Pace (filler) | Correctly absent |

Kuma Cut and Shaved Egghead are the other projects already in the extension. Both cover Egghead only, so neither has 878–899 material.

### Integrated edits

| Season/position | Edit | Original episodes | Project | Pixeldrain file | Audio |
| --- | --- | --- | --- | --- | --- |
| 15/1 | The Fifth Emperor | 878–880 | One Pace (Reverie 01) | `k9TAcApV` | 1 AAC track tagged eng, spoken English |
| 15/2 | A Beautiful World | 881–885 | One Pace (Reverie 02) | `XTYkykTo` | 1 AAC track tagged eng, spoken English |
| 15/3 | The Empty Throne | 886–889 | One Pace (Reverie 03) | `7N72un1a` | 1 AAC track tagged eng, spoken English |
| 16/1 | Onward to Wano | 890–891 | One Pace (Wano 01) | `LMSmTxDn` | 1 AAC track tagged und, spoken English |
| 16/2 | Seppuku | 892–894 | One Pace (Wano 02) | `YizsqMyh` | 1 AAC track tagged und, spoken English |
| 16/3 | Amigasa Village | 894, 897 | One Pace (Wano 03) | `gc6YnZSs` | 1 AAC track tagged und, spoken English |
| 16/4 | Tsuru Returns the Favor | 898–899 | One Pace (Wano 04) | `QP29aCmT` | 1 AAC track tagged und, spoken English |

All seven files are the 1080p standard cut, not the Extended Cut. Their SHA-256 hashes, sizes and durations are in [`research/gap-fill-fan-edits.csv`](research/gap-fill-fan-edits.csv). Spoken English was identified with Whisper language detection at 240 s and 540 s, scoring 0.91–0.99. Each edit has its own 480×270 still, `assets/expansion/episodes/<id>.jpg`, at a recorded frame time. None of the stills is a near-duplicate of any existing still (dHash > 5). The synopses are original text.

Muhn Pace and One Pace number Wano edits identically: Muhn Pace Wano 16 corresponds to One Pace Wano 16. One Pace Wano 04 ends at 899 and Muhn Pace Wano 05 starts at 900, so there is no overlap at the join. Episode 894 appears in both Wano 02 and Wano 03 because One Pace splits that episode between the two edits.

### Navigation change

Cloudstream orders seasons by number, and no number fits between Whole Cake Island (14) and Wano (15). The owner chose these changes:

- **Season 15 becomes *Reverie Arc*. Wano moves to season 16.**
- **Wano positions equal Wano edit numbers:** One Pace 1–4, Muhn Pace 5–30, One Pace 31–63 and Muhn Pace 72–95. Positions 64–71 stay free because Muhn Pace's numbering resumes at 72.

Cloudstream keys resume history on season and episode position, so saved Wano progress from v8 will not line up after this update. Cloudstream may show stale v8 progress from Wano positions 1–3 on Reverie 1–3.

## Remaining gaps, by priority

### 1. Edits deleted from Pixeldrain (fixed on this branch)

Production v8 still lists these two Muhn Pace edits, but their files are gone, so the stories are missing there. This branch replaces them with the matching One Pace English-dub edit.

| Original episodes | Lost edit | Replacement | Position |
| --- | --- | --- | --- |
| 526–527 | Muhn Pace Fish-Man Island 03 *10,000 Meters Under the Sea* (`A7NRZuaf`) | One Pace Fishman Island 03 *10,000 Meters Under the Sea*, 1080p (`aEb7DHcf`) | 9/1, the slot the Muhn Pace edit held |
| 1034–1036 | Muhn Pace Wano 71 *Robin and Her Friends* (`8ZxdEP7k`) | One Pace Wano 63 *The Ham*, 1080p (`BA1YiBCW`) | 16/63, its One Pace edit number |

Both replacements have one AAC track tagged und. Whisper identified spoken English at 240 s and 540 s, scoring 0.97. Hashes, sizes and durations are in [`research/gap-fill-fan-edits.csv`](research/gap-fill-fan-edits.csv). Each has its own still, and neither still is a near-duplicate of any other (dHash > 5). The synopses are original text, checked against the episode summaries.

The provider shows a replacement only while the Muhn Pace file it stands in for is absent from the live Pixeldrain list (`ExpansionMetadata.replacedMuhnPaceFiles`). If Muhn Pace re-uploads either file under the same id, the Muhn Pace edit returns and the One Pace edit is hidden, so the story is never listed twice. Saved progress on the old Muhn Pace Wano 71 position does not carry over to Wano 63.

### 2. Middle of Wano: 957–1034 (fixed on this branch)

Muhn Pace never published Wano 31–67, and Wano 68–70 are listed but deleted. One Pace Wano 31–62 now fill 957–1034 at their own One Pace positions, so Wano reads 1–30, 31–62, 63 and 72–95. The only episodes not covered between 957 and 1036 are the two recap episodes One Pace leaves out, 1029–1030. The audit reports no gap left in Wano.

| Wano | Edit | Original episodes | Quality | Pixeldrain file |
| --- | --- | --- | --- | --- |
| 31 | Big News | 957 | 720p | `dtLNSmBs` |
| 32 | Ultimate | 958 | 720p | `rDmi21jD` |
| 33 | The Designated Port | 959–960 | 720p | `Y4Apixyb` |
| 34 | The Day of the Mountain God | 960–961 | 720p | `mNorEiRN` |
| 35 | Daimyo and Retainers | 961–963 | 720p | `FqbbU52H` |
| 36 | Oden's Adventure | 963–964 | 720p | `r6yWNGqb` |
| 37 | Roger and Whitebeard | 964–967 | 720p | `dze4zHDM` |
| 38 | Roger's Adventure | 967–968 | 720p | `4XnsxJEa` |
| 39 | Fool of a Lord | 969–971 | 720p | `haJqw8yQ` |
| 40 | Oden Was Meant to Boil | 971–975 | 1080p | `Usn4fXut` |
| 41 | The Kozuki Clan | 975–977 | 1080p | `Ug3nkXdy` |
| 42 | Kin'emon's Clever Ruse | 978–980 | 1080p | `wDkXF1Ay` |
| 43 | The Party's Off!!! | 981–982 | 1080p | `vr8153Sz` |
| 44 | A Family Matter | 983–985 | 1080p | `ovDSCWQN` |
| 45 | Fighting Music | 985–988 | 1080p | `gsdV8Bzf` |
| 46 | Thunder | 988–991 | 1080p | `U6ZyPaSP` |
| 47 | My Bible | 991–994 | 1080p | `ecBQqq6n` |
| 48 | Retainers of Glory | 994–997 | 1080p | `yrnbGExM` |
| 49 | I Can't Imagine Losing | 997–1000 | 1080p | `VFBFwoVK` |
| 50 | Army of One | 1000–1003 | 1080p | `r27ZyQk6` |
| 51 | Remnants | 1003–1006 | 1080p | `pGypGGA8` |
| 52 | A Kunoichi's Oath | 1006–1009 | 1080p | `aKUp22bQ` |
| 53 | Flame Clouds | 1009–1011 | 1080p | `pbCbveKU` |
| 54 | The Sake I Brewed To Drink With You | 1012–1014 | 1080p | `AzaAjTrS` |
| 55 | Straw Hat Luffy | 1015 | 1080p | `xqVMHPPz` |
| 56 | Battle of Monsters on Onigashima | 1016–1017 | 1080p | `oS3oLTc1` |
| 57 | Millet Dumplings | 1018–1020 | 1080p | `ZnL4vfwQ` |
| 58 | The Honorable Hyogoro "the Flower" | 1020–1022 | 1080p | `sNKZ6zXX` |
| 59 | Leader of the Mt. Atama Thieves, Ashura Doji | 1023–1025 | 1080p | `BJdEfhTA` |
| 60 | Conqueror's Haki | 1025–1028 | 1080p | `4DUKwnsi` |
| 61 | The Sweet Bean Code | 1028, 1031–1032 | 1080p | `xPKYVsvY` |
| 62 | Anarchy in the BM (Big Mom) | 1032–1034 | 1080p | `TUDvhULR` |

Every file is the English-dub release listed on onepace.net, in the `[909-1057] Wano [En Dub]` Pixeldrain list (`NADiYYhV`). Each is live, an MP4 with one video and one AAC track, and its SHA-256 matches the list's published hash. Whisper found spoken English in at least two 25 s passages per file at 0.9 or higher, and no file had Japanese dialogue. Wano 35 and 41 each have an inserted Japanese song in one passage, and the quieter battle passages in several files returned no speech, so each was sampled at more points. Each edit has its own still, none a near-duplicate of any other still, and its synopsis is original text written from the episode summaries.

**Wano 31–39 are 720p, by owner decision.** onepace.net lists them only as 720p English dubs, and no 1080p English dub exists in any project that was checked. The catalogue minimum is an English dub of at least 1080p. The owner chose to include these nine anyway, because the aim is to have no missing episodes. They are the one named exception (`ExpansionMetadata.below1080Exceptions`, and `BELOW_MINIMUM_EXCEPTIONS` in the generator). The 1080p minimum still applies to every other edit: the generator, the catalogue and the playback adapter reject any other file below it, and a test asserts that the sub-1080p set is exactly Wano 31–39. If a 1080p English dub of any of them appears, swap the file and remove it from the exception set.

### 3. Arc openings and endings, where One Pace already had a 1080p dub

Only 1080p English dubs qualify, apart from the Wano 31–39 exception above. Rows marked *excluded* have a One Pace dub below 1080p. The owner has not asked for the same fallback there.

| Arc | Missing original episodes | One Pace English dub |
| --- | --- | --- |
| Enies Lobby | 263–278 | Enies Lobby 01–10, 1080p |
| Enies Lobby | 308–312 | Enies Lobby 23 (partial) and 24–25, 720p only: *excluded* |
| Post-Enies Lobby | 313–322 | Post-Enies Lobby 01–04, 1080p (Muhn Pace 01–03 are deleted) |
| Post-War | 490–509 | Post-War 01–06, 720p only: *excluded* |
| Return to Sabaody | 517–522 | Return to Sabaody 01–03, 720p only: *excluded* |
| Fish-Man Island | 523–525 | Fishman Island 01–02, 1080p (Muhn Pace 01–02 are deleted) |

### 4. Before Enies Lobby: episodes 1–262

The catalogue starts at Enies Lobby. One Pace has English dubs for every arc from Romance Dawn to Water Seven, including the side stories *Gaimon*, *Buggy's Crew*, *Koby-Meppo* and *Daddy the Father*. The audit counts 87 One Pace story units with a 1080p dub, including most of Romance Dawn through Drum Island, 12 of Skypiea and 7 of Alabasta. Jaya, Water Seven, *Koby-Meppo*, 13 of Skypiea, 14 of Alabasta and 6 of Long Ring Long Land are 720p only and are *excluded*. **Whisky Peak (64–67) has no One Pace English dub at any quality.** Other projects were not researched for it.

### 5. No fan edit exists

- **Egghead 1141–1155.** These positions are reserved but unfilled. One Pace stops at 1130, and Kuma Cut and Shaved Egghead stop at 1140.
- **Whisky Peak English dub** (above). The *One Piece Fan Letter* special is subtitles only.

## Other findings

- **Muhn Pace releases not in the catalogue:** Enies Lobby 10, Post-Enies Lobby 01–03, Fishman Island 01–02, Wano 68–70 and the V2 group-shot Fish-Man Island 15 are all `not_found` on Pixeldrain. The live alternates (Wano 80/84/87/92 *Alt* and Whole Cake Island 15/16 *Fillerver*) are different cuts of stories already listed. They are excluded on purpose because they would duplicate coverage.
- **Duplicates:** none. The Fish-Man Island 15 copy from the group-shot list is still hidden. Episodes that two consecutive edits share are split episodes.
- **Non-story episodes the editor kept:** 466 (Marineford) and 1084 (Muhn Pace *Wano 94 - Filler*). Both are intentional.
- **Partial units (mapping artefacts, not missing story):** Enies Lobby 15 (291–292), Enies Lobby 23 (308–309, which is real and listed above), Post-Enies Lobby 02 (315–316), Post-War 06 (507–509) and the *If You Could Go Anywhere…* special (453, 455–456).
- **Arcs that look populated but are not complete:** Enies Lobby starts at edit 11, Post-Enies Lobby has 2 of 6 One Pace units, Post-War has 2 of 8, Fish-Man Island has no edits 01–02 (523–525).

## Re-running the audit

1. Refresh the three snapshots in `docs/research/coverage/` with the onepace.net watch page, the Muhn Pace index and the Pixeldrain list API.
2. Update `SNAPSHOT` in `scripts/audit_coverage.py`.
3. Run `python3 scripts/audit_coverage.py`.

`tests/test_coverage_audit.py` fails if a known gap disappears without an edit being added, or if a filled range is reported as missing again.
