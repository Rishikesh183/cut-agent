# Mobile timeline and export contract

Verified against app 0.22.0. The native project marker is **cutagent-native**, version
**15**. App version, native project version and Room database version are separate.
The Kotlin source of truth is `model/Timeline.kt`, with `decodeProject` and geometry
in `model/CanvasGeometry.kt`. The export entry point is
`RenderPlan.build(project, sources, preview=false)`.

## JSON files

- [Native project example](examples/native-timeline.json): a 10-second portrait edit
  with a five-second trimmed video, five-second generated background, join effect,
  text, independent audio and a photo overlay.
- [Asset metadata example](examples/native-assets.json): three Source records for
  that edit. File paths are illustrative; the actual media is not included.
- [One audio item JSON Schema](schemas/audio-item.schema.json): the Music model.
- [One asset item JSON Schema](schemas/asset-item.schema.json): the Source model.

The example omits some optional fields, which decode to Kotlin defaults. Native
autosaves serialize defaults too (`encodeDefaults=true`). Unknown fields are
rejected (`ignoreUnknownKeys=false`); do not insert an interchange wrapper into
the native decoder. Native versions 1–14 upgrade to 15 on decoding; new output
should write version 15. There is no general JSON-file import UI or complete
legacy web-format interchange implementation.

| Concept in an external exporter | Native representation |
| --- | --- |
| Video/main timeline | `project.clips[]`, ordered and contiguous |
| Text and captions | `project.titles[]` |
| `audio[]` | `project.music[]` (independent audio only) |
| Photo/video overlays | `project.images[]`; the historical name includes videos |
| `assets[]` | Separate `Source` records, resolved by `sourceId` |
| Canvas/export settings | `project.output` |
| Master audio mute | `project.muted` |

Project name, ID, revision and modification time live in `ProjectRow`, outside
the native project JSON. Managed media metadata lives in `SourceRow.json` in the
same Room database. Jobs hold an immutable project JSON snapshot and revision;
the export service resolves Source records separately. Neither `audio` nor `assets`
is a valid native root key. An external envelope such as `{ "timeline": ..., "assets": ... }`
needs an adapter that extracts the project, makes the media available and builds
the source lookup; that envelope is not directly accepted by `decodeProject`.

## Timing and compositing rules

1. All `*Us` values are signed 64-bit integer **microseconds**. One second is
   1,000,000. Layer visibility is `[startUs, endUs)`, with end exclusive.
2. A main clip's `inUs`/`outUs` are source offsets. Its timeline duration is
   `floor((outUs - inUs) / speed + 0.5)` microseconds, matching Kotlin's positive
   `roundToLong`. Its timeline start is the sum of previous clip durations.
   There is no serialized main-clip `startUs` or project `durationUs`. The project
   ends at the sum of main-clip durations; add a background clip for a blank span.
3. Titles, images and music use absolute timeline `startUs`/`endUs`. Their ends
   cannot exceed the edit. Extra UI lanes are derived from interval collisions;
   lane numbers, zoom, folded rows and playhead are not part of the project JSON.
4. Music reads source `[inUs, inUs + endUs - startUs)`. This span must fit the
   source, which must have `hasAudio=true`. Music has no speed, loop, pan or
   pitch fields. Audio on main/video-overlay media instead uses that clip/layer's
   `volume` and `muted`. Master mute silences all three routes.
5. Music gain is linear. Fade-in and fade-out are durations relative to the audio
   item's span, evaluated by PCM sample count. The envelope uses the smaller of
   the clamped fade factors, multiplied by volume. Empty audio spans are silence.
6. For video overlays, `inUs` is the source start, `speed` is 0.25–4 and optional
   `sourceOutUs` preserves an exact source end after fractional-speed edits. If
   absent, source span uses nearest-integer, ties-to-even
   `round((endUs-startUs)*speed)`; do not assume the fields use seconds.
   Source/timeline spans must agree within two microseconds under
   validation. Still overlays are not bounded by their five-second source metadata.
7. Main video is the base, `images[]` are above it and all titles are above media.
   Within `images[]` and `titles[]`, later entries paint above earlier entries.
   Preserve array order even when sorting/grouping timeline lanes for display.
8. Join transitions live on the **left** clip as `transition.rightId`, `preset`
   and `durationUs`. `rightId` must name the next clip. The effect is split around
   the boundary, clamped to neighboring clip durations, and does not shorten clips. The new photo_crossfade preset instead fades a render-only
   outgoing photo scene above the incoming photo after the cut; it requires two photos. Other presets remain boundary effects.

## Framing and styling

- `output.width`/`height` are pixel dimensions. For explicit ratios, store the
  intended matching dimensions too; the renderer only derives dimensions for
  `ratio="original"`. Original uses the first source's displayed orientation,
  rounded up to even dimensions; a first generated background uses 720×1280.
- `output.ratio` accepts `original`, `9:16`, `16:9`, `2:3`, `3:2`, `4:5`, `5:4`,
  `1:1`, and model-level `custom`. `cover=false` contains source media; true fills
  by cropping. `background` is a `#RRGGBB` canvas color, distinct from a timed clip.
- `x`/`y` are normalized canvas center positions: 0 at top/left, 0.5 at center,
  1 at bottom/right. Crop edges are normalized source fractions, not pixels or
  0–100 percentages. Overlay `width` is relative to canvas width. Rotation is in
  degrees. Stretch factors are multipliers, not dimensions.
- Main framing lives in `geometry` (`scale`, `x`, `y`, `crop`, `fitCrop`). Main
  rotation is `effects.rotation`; overlay rotation is its top-level `rotation`.
  Preserve `fitCrop` after interactive cropping so fitting does not crop again.
- Main masks default to canvas space (`maskLocal=false`); overlays default to
  layer space (`maskCanvas=false`). Preserve these flags. Cutout modes are `off`,
  `people` (keep the person) and `background` (keep the background).
- `Grade` is the serialized `effects` object for both clips and overlays. It
  contains manual color settings, flip/mirror, `look`/`lookAmount`, and one
  `effect`/`effectAmount`/`effectSpeed` plus `clockOffsetUs`. Filter/effect IDs and
  shader semantics are in `VideoLooks.kt`/`EditorShader.kt`; using only their names
  in another renderer will not reproduce their pixels automatically.
- Motion keys use clip/layer-local timeline microseconds. Entrance/exit durations
  also use timeline microseconds; preserve the preset IDs and easing intervals.
- Title size, text decoration padding/stroke/radius and caption spotlight padding
  scale by `output.height / 720`, not device dp. `wrapWidth` is a fraction of canvas
  width; zero means automatic (0.85). Typeface IDs map through `TextStyle`/`FontBook`.
  Custom `custom_<sha256>` fonts require the corresponding private `.font` file;
  fonts are a separate library, not Source records in the asset list.
- Captions are ordinary Title items with `captionGroupId`, optional `wordStyle`
  (`none`, `alternating`, `spotlight`), decoration and reversible `capitalize`.
  Current word highlighting estimates word timing within the cue; there is no
  per-word timestamp array inside Title.

## Export and current limits

The app turns the project/source lookup into a Media3 Composition with shared
GLES effects and text rasters. Preview uses a reduced canvas; export uses resolved
output dimensions and requested frame rate. MP4 export encodes **H.264 + AAC**.
Use `preview=false` to avoid exporting a draft. Validate before rendering and make
all referenced media/font files available at renderer-local paths. A phone's
private path is not a usable path on a server or another phone; JSON alone does
not transfer its bytes. SHA-256 helps check copied content, but the renderer does
not automatically fetch assets by digest.

Current validator limits include 1,000 main clips, 200 titles, 64 overlays (up to
32 videos) and 8 independent audio items. At most 8 overlay/text items can appear together, including at most
3 simultaneous video overlays. Audio's limit is total items, not just overlaps.
Main trims retain at least 50,000 microseconds. FPS is 12–60 in the model (the UI
offers 24/25/30/50/60). Resolved dimensions must be even and 2–16,384, which is a
validation bound, not a promise of encoder support. 1080p60 targets depend on the
device; HDR import is rejected. Media-specific relationships and GPU/codec/file
validity are not expressible by the two item JSON Schemas alone.

See [filters/effects](INSHOT-FILTERS-EFFECTS.md), [transitions](CLIP-TRANSITIONS.md),
[captions](CAPTIONS-PLAN.md), [fonts](FONTS.md) and [downloads](DOWNLOADS.md) for the
implemented UI and rendering behavior.

## Schema 15 library additions

[Animation library controls/JSON](ANIMATION-LIBRARY.md) and [field schemas](schemas/library-fields.schema.json) document key opacity/blur/mask positions, Back easing, frames/shadows, point effects, counters and blurred canvas fill. Existing audio and Source item shapes are unchanged.
