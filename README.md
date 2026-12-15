# Fieldmark

A private bird-listing app for Android, plus a desktop page for reviewing your lists at home.
Lists stay on your phone: the app has no internet permission, no account, and nothing is public.

## Install on your phone

1. Download the APK from the [latest release](https://github.com/Timmy529/Fieldmark/releases/latest)
   (or copy `Fieldmark-1.2.0.apk` from this folder) to your phone.
2. Open it on the phone. Android will ask you to allow installs from that source (Files, Drive,
   or Chrome); allow it once, then tap **Install**.
3. Updates: Settings → **Check for updates** opens the latest release in your browser (the app itself
   stays offline). Install a newer APK the same way; your lists are kept.

The APK is signed with this PC's Android debug key, so later builds from this same folder on this
same PC install over it as updates. If you ever rebuild on a different computer, back up first
(Settings → Save a backup), uninstall, install, then restore.

## What the phone app does

- **Bird Index**: the ABA Checklist (v8.19, Jan 2026) for North America, updated for the 2026
  taxonomy changes (1,164 species; see below). Search by
  common name, scientific name, 4-letter banding code (`AMRO`), or older names (`Gray Jay` finds
  Canada Jay). Typos are tolerated (`empidax`). Filters: **Birds of [state]** (species recorded
  there), **Targets** (birds recorded in a state that aren't on your life list, most-reported
  first), your life list, and "sp." entries.
- **Unidentified birds**: genus entries (`Empidonax sp.`, `Spizella sp.`), group entries
  (`peep sp.`), and your own custom entries; logged but not counted as species.
- **New List**: date, start time, location name, county, state; all optional. **Use my location**
  shows your coordinates and GPS accuracy and fills in county and state from boundaries built into
  the app, so it works with no signal. It warns when you're near a county line and suggests spots
  you've birded nearby. A live timer runs until you tap Finish.
- **Adding birds**: the index is narrowed to birds of the list's state (with an "All birds" switch).
  Rare-for-the-state birds are flagged "Unusual in TX", and birds on the list are badged **Lifer**,
  **New for TX**, **New county bird** or **First of 2026**.
- **Species pages**: a **Sibley ID** button (opens the Sibley app with the name copied for its
  search; Sibley has no way to jump straight to a species), **Merlin** when installed, an offline
  description with ID, voice, behaviour, nesting, range and status sections, a "Did you know?" fact,
  your records, and links to Macaulay Library, eBird, All About Birds, Audubon, xeno-canto,
  iNaturalist and Wikipedia.
- **Your Lists, States map, Stats**: as in 1.0 (sorts, search, tile map, sight vs. ear, high counts).
- **Life list rule** (Settings → Life list → *Count birds only heard*): on by default, so any bird
  you identified counts, as in ABA and eBird listing. Turn it off and a bird you've only heard stays
  in your lists but doesn't add the species to your life, year, state or county totals (or earn a
  Lifer badge) until you see it; it shows as a Target in the Bird Index. Entries marked neither
  seen nor heard, such as eBird imports, still count.
- **Backup & import/export** (Your Lists → ⚙):
  - Save a backup (one small `.json` file), or turn on **automatic backups** to a folder (daily
    and whenever you finish a list).
  - Restore by adding missing lists, or replace everything.
  - **Import your eBird data** (My eBird → Download My Data; open the `.zip` or `.csv`). Importing
    the same export again adds nothing (checklists are matched by submission ID). A checklist you
    also logged in Fieldmark (same day, close start time, mostly the same birds) is merged into that
    list instead of duplicating it: it only fills in missing details (time, duration, coordinates,
    counts, comments) and adds birds, never changing what you entered.
  - Export a spreadsheet (CSV), or an eBird Record Format CSV if you ever want to submit lists.

## Importing the birding log spreadsheet

`tools/import_birding_log.py` turns the "Birding Log" spreadsheet (one tab per outing, plus the
Masterlist and Yard List tabs) and, optionally, the eBird export into one file to restore:

```bash
python tools/import_birding_log.py "2026 Birding Log (Current).xlsx" --ebird MyEBirdData.csv -o "Fieldmark import.json"
```

Then on the phone: Settings → Restore from a backup → that file → **Add missing lists**.

- Each tab is paired with its eBird checklist, and the pair becomes one list: eBird's time,
  duration, coordinates, counts and comments, plus the tab's seen (Visual) / heard (Auditory)
  marks. "ID'ed" birds take seen/heard from the Masterlist.
- Unverified Merlin detections go in the list notes (`--merlin heard` logs them as heard-only).
  Birds on a tab but not on its eBird checklist are added and listed in the report
  (`--extras notes` puts them in the notes instead). Where the tab and eBird disagree within a
  genus (e.g. Glossy vs. White-faced Ibis), eBird's later ID is kept.
- The Yard List becomes an undated "Yard" list; Masterlist species with no outing at all go on an
  undated "Other sightings" list.
- Spelling slips are matched to the species list (e.g. "Bnarn Swallow" → Barn Swallow); every
  correction is printed and saved in a `… report.txt` next to the output, so check it.
- Safe to re-run and re-import: lists have stable IDs, and the eBird-based ones carry their
  submission IDs, so importing a newer MyEBirdData.csv in the app later only adds new checklists.

No extra Python packages are needed; the script reads .xlsx files with the standard library.

## Fieldmark Desktop (photos, sounds, maps, charts)

`Fieldmark Desktop.html` is a single file you open in Chrome or Edge (Firefox works too). Load a
backup file from the phone, then:

- browse lists and your life list, filtered by year and state, counting seen-or-heard or seen-only
  birds (starts at the phone's life list setting, which backups carry);
- **attach your own photos, recordings and videos**: drop them on a bird in a list;
- see an offline **map** of species by county or state, or each list as a dot;
- explore **insights**: life list growth, lists per month, start times, seasonality grid,
  eye vs. ear, favourite places, biggest lists, highest counts, year by year.

Photos and sounds are stored in the browser on that computer (not on the phone). Use **Backup &
data → Export library** now and then to keep a copy, or to move it to another computer. Loading
a newer phone backup keeps every attachment linked. The page never uploads anything, and its
maps are drawn from boundaries built into the file (no map servers).

## Building

Requires the Android SDK (set up on this PC via `local.properties`), a JDK 17+, and Python 3.

```bash
./gradlew :app:assembleRelease   # -> app/build/outputs/apk/release/app-release.apk
./gradlew :app:testDebugUnitTest # search, statistics, CSV and eBird import tests
python tools/build_desktop.py    # -> "Fieldmark Desktop.html"
```

Desktop source is in `desktop/src` (plain HTML/CSS/JS, no dependencies);
`desktop/test/sample-backup.json` is made-up data for trying it out.

## Updating the bundled data

| Data | Command |
| --- | --- |
| Species list (new ABA checklist) | `python tools/build_taxonomy.py ABA_Checklist-X.YY.csv national_county2020.txt`, then bump `TaxonomySeeder.VERSION` |
| eBird codes, state species lists, descriptions | `python tools/build_guide.py ebird_taxonomy.csv <cache folder>` (uses the iNaturalist and Wikipedia APIs; results are cached) |
| 2026 splits and renames | `python tools/taxonomy_2026.py` after the two above, until an ABA checklist includes them |
| County/province boundaries (phone + desktop) | `python tools/build_geo.py cb_2020_us_county_500k.kml national_county2020.txt ne_10m_admin_1.geojson` |

Re-run `tools/build_desktop.py` after any of these so the desktop page picks up the changes.

## 2026 taxonomy changes

Applied on top of ABA v8.19 from the AOS 67th Supplement (October 2026) and the 2026 eBird/Clements
update. Names follow eBird where the two differ; the AOS spelling and the old name still find the
bird in search.

| Before | Now |
| --- | --- |
| Willet | **Prairie Willet** (inland and Pacific; winters on all coasts) and **Saltmarsh Willet** (Atlantic and Gulf coast breeder, gone Nov–Feb) |
| Marsh Wren | **Western Marsh Wren** and **Eastern Marsh Wren** (AOS: Marsh-Wren) |
| Great Egret | **American Egret**; Great White Egret is the Old World bird (Aleutian vagrant). eBird hasn't split this one yet, and eBird imports of "Great Egret" become American Egret. |
| Tufted Flycatcher | Tawny Tufted-Flycatcher |
| Red-legged Thrush | Western Red-legged Thrush |
| Painted / Slate-throated Redstart | Painted / Slate-throated Whitestart |
| Pacific Wren, Winter Wren | genus *Nannus* (names unchanged) |
| Wren, nuthatch and gnatcatcher order | AOS 2026 sequence |

Records you logged before the update are moved automatically by place and season, the way eBird
did it: e.g. a winter or inland willet becomes Prairie Willet, and a Marsh Wren west of about
105°W becomes Western. Where the map can't tell (a summer willet on the Atlantic or Gulf coast, a
marsh wren on the Great Plains), the record becomes "Prairie/Saltmarsh Willet" or "Eastern/Western
Marsh Wren", which doesn't count as a species. Open it and tap the one you had under **Which one
was it?**. Old backups and older eBird exports are sorted the same way when you restore or import
them. Whimbrel, Yellow Warbler and Fea's Petrel were already split in v8.19.

## Data sources

- Species: ABA Checklist v8.19, © American Birding Association, with the 2026 AOS and eBird changes, bundled for personal
  record-keeping only. Publishing this app would need ABA's permission or a different list.
- Descriptions and "Did you know?" facts: English Wikipedia, CC BY-SA 4.0.
- Which birds occur in each state: iNaturalist research-grade observation counts.
- eBird/Macaulay species codes: eBird/Clements taxonomy, Cornell Lab of Ornithology.
- Counties and county boundaries: U.S. Census Bureau (2020 cartographic boundaries; public domain).
- Province and state outlines: Natural Earth (public domain).
- Hawaii-only flags: curated from Wikipedia's *List of birds of Hawaii*.
