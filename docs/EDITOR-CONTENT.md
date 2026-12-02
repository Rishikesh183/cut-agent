# Offline guide and starter content

The guide includes short cloud captions, alternating word colors/sizes and moving
word backgrounds (33 articles, contentVersion 17, app version 0.22.0). Optional
recognition prefers Groq with Gemini backup; hosted Whisper and explicit OpenAI
remain configurable. Normal
editing and the guide remain offline. See [caption storage and implementation](CAPTIONS-PLAN.md)
for schema 15 text decoration/group IDs/word styles, disposable recognition-cache JSON and the
separate encrypted personal credential store. These credentials are never RAG input.

## Guide and future RAG

Home → **Editor guide · features & buttons** opens the searchable offline tutorial.
The app renders `app/src/main/assets/guide/editor-guide.json` directly, using
`GuideCatalog` / `GuideArticle` in `model/EditorLibrary.kt`. No AI API, database,
embeddings or network permission is needed to read the guide.

The canonical UTF-8 JSON has `schemaVersion`, `contentVersion`, `appVersion`,
`locale`, and `articles`. Each article has a permanent `id`, `category`, `title`,
`summary`, UI `location`, `prerequisites`, ordered `steps`, `tips`, `keywords`,
`related` IDs and an optional `status` (default `available`). Do not reuse a
feature ID for a different tool. Increment contentVersion after guide changes;
change schemaVersion only for an incompatible shape. Update appVersion when the
documented UI changes. Keep unavailable functionality explicit in the text.

Run `python tools/export_guide.py` after editing the JSON. It writes
`knowledge/editor-guide.jsonl`, with one small self-contained document per
feature, deterministic document IDs, version/locale/category/status metadata,
related IDs, the canonical source path and a SHA-256 content hash. The generated
file is for development/future ingestion; it is not a second app data source.

In phase 2, embed these documents and upsert by document ID, skipping unchanged
content hashes. Filter retrieval by app version and locale; remove documents
deleted from the current catalog. Keep location, prerequisites and limitations
with each retrieved answer so the AI can point to real controls. The guide
describes the UI; it is **not** an executable action/permission schema. Commands
that modify an edit still need their own validated tool contract. No vector
database/provider is selected or integrated in this phase.

Current additions: 21 built-in transition presets in four packs, overlay mirror/masks and device font import. See [comparison, usage and storage details](EDITOR-PARITY.md).

The font picker now has 22 choices across six categories, with 14 new licensed
Google Fonts families. [Font catalog, provenance and custom import](FONTS.md).

## Where assets and saved edits live

| Content | Packaged definition/resource | Per-project saved data | Runtime work |
| --- | --- | --- | --- |
| Entrance/exit animations | Kotlin presets/math and shared GPU shader | Preset ID and duration on clip/title | Evaluate enabled animation at current time |
| Color looks and masks | Kotlin defaults and GPU shader | Grade/mask numbers | Apply enabled shader operations |
| Motion keys | Interpolation/easing code | Timed poses and easing IDs | Sample current pose |
| Imported fonts | Validated TTF/OTF copied under private files/fonts with SHA-256 IDs and JSON labels | Stable font ID on title/caption; shared across project history | Load selected typefaces on demand; cache; missing font falls back to Roboto |
| Fonts | Licensed TTFs in `assets/fonts`, catalog in `TextStyle.kt` | Font ID, size, style, wrapping/alignment | Load typeface and rasterize changed/visible text; cache result |
| Solid/gradient backgrounds | Shader code and preset colors | Background style, colors, direction, clip duration | Generate pixels on GPU; no full-size background files |
| Sound effects | PCM WAVs and `assets/sounds/catalog.json` | Normal Source reference + Music timing, volume and fades | Decode/mix active audio only |
| Future two-video transitions | Not implemented yet | Will need a versioned overlap/transition model | Would decode/blend both participating videos |

Projects and branching Undo/Redo snapshots are JSON inside the private Room
database `cutagent.db`. Imported media and selected built-in sounds are managed
files under the private `files/sources/` directory; the source table stores paths
and metadata, not the media bytes. Originals stay untouched. Sources referenced
by any saved Undo/Redo version remain available; unused copies are reclaimed by
the existing project-deletion cleanup. App-private storage is not a cloud backup.

Bundled resources add installation size, but unused preset definitions and sound
files do not run per frame. Fonts load on demand and are cached. There is no
eager decoding of the whole sound pack. A sample player is created on first
audition, only one library sample plays at a time, and it is released when the
panel closes. Backgrounding stops auditions. The main edit pauses during library
use so it does not compete audibly with the sample. Imported cues use the same
preview/export audio path as user music. Adding many active audio tracks still
adds decode/mix work; GPU effects, simultaneous video decoders, large text
rasters and person segmentation have their own costs. A small curated library
is practical, but device smoothness must be measured on hardware.

To add animation/color presets, extend the supported catalog/validator and
preview/export implementation together; retain old saved IDs/parameters. For
fonts, bundle properly licensed TTFs plus their license, add stable IDs to
`TextStyle.fonts`, and check both regular/bold rendering. Additional downloadable
packs would need manifests, immutable versions/hashes and references preserved
for existing edits; that download feature is not implemented.

## Sound pack v1

**Layer → Sound effects** contains Air whoosh (0.65 s), Whip (0.28 s), Pop
(0.18 s), Soft click (0.09 s), Low impact (0.65 s) and Mini riser (1.25 s).
They total **273,684 bytes** of mono 44.1 kHz, 16-bit PCM WAV data including
headers. They are synthesized originals, dedicated under CC0; they do not copy
branded samples or third-party recordings. See `assets/sounds/LICENSE.txt`.

Each catalog entry has a stable ID, asset path, exact duration, default volume
and SHA-256. `tools/generate_sound_pack.py` deterministically regenerates this
pack using Python's standard library. Treat published pack versions as immutable;
increment packVersion when changing a cue's bytes. The managed source ID contains
packVersion and sound ID. Existing projects retain their selected audio copy
through future app updates.

Add inserts at the playhead at 70% gain, with the sound's actual duration, clipped
to the remaining edit. At the exact video end it is placed immediately before
the end. Positions within the last 0.05 seconds snap back just enough to retain
an editable minimum span. This differs deliberately from imported audio's
five-second default. The existing eight-audio-layer limit still applies.
Audio controls, drag/trim, copy/delete, Undo/Redo, master mute and MP4 export
continue to use the same project schema; no project migration is required.

## Motion and sound library v2

[The animation/photo library](ANIMATION-LIBRARY.md) adds opacity/blur/mask keys, Back easing, photo crossfades and frames, point effects, editable text counters and blurred canvas fill. Pack v2 has 13 cues and totals 1,007,816 WAV bytes; the v1 section above describes the original six unchanged files.
