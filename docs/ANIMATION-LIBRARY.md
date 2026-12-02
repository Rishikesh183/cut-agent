# Editing library: animation, photo styling and sound

App 0.22.0, native project schema 15. Existing native v1–v14 projects decode with
neutral defaults; their appearance stays unchanged. Preview and MP4 export use
the same shader and timeline samplers. No speech/model/API call is used by these
features. The implementation follows four steps: additive saved fields and
validation, shared render math, controls in the existing lower panel, then
history/trim/split, native text, GPU pixel and UI regression checks.

| Requested feature | Where it lives | Saved fields |
| --- | --- | --- |
| Opacity and source blur keys | Select clip/overlay → Edit → Motion | `keys[].opacity`, `blur` |
| True photo crossfade | + between adjacent main photos → Classic → Photo crossfade | Left clip `transition.preset="photo_crossfade"` |
| Border, polaroid card, drop shadow | Select clip/overlay → Edit → Frame | `frame` |
| Timed flash/shake | Effects → Timed flash / shake, or Point FX tab | `pointEffects[]` |
| Back easing | Motion → Easing to next key | `back_in`, `back_out`, `back_in_out` |
| Word reveal, slam, count up | Select text → Effects → Entrance | `entrance.preset`; `counter` for count up |
| Extra sounds | Layer → Sound effects | Existing normal Source + Music route |
| Mask-position keys | Mask chooses the shape; Motion → Keyframe mask position | `keys[].maskX`, `maskY` |
| Blurred canvas fill | Canvas → Canvas fill → Blurred video | `output.fillMode`, `blurFill`, `blurFillDim` |

## Keyframes and photo sequences

Use playhead time, adjust the pose/opacity/blur, then Add / update key. Select an
existing diamond to edit it with automatic saving. Key opacity multiplies the
base layer opacity and boundary-animation alpha; it is not an absolute override.
Blur strength is 0–1 source blur. **Add fade in / out keys** inserts short opacity
ramps while retaining sampled transform/blur/mask poses and their easing intervals.
You can also overlap photo overlays and animate the upper layer's opacity.

For consecutive main-track photos, Photo crossfade adds a render-only outgoing
photo scene above the next photo and fades its full composited canvas from alpha
1 to 0. This blends both photos and their backgrounds instead of fading to black.
It starts at the cut, clamps to the selected duration and both neighboring clip
lengths, preserves total edit/audio/caption times, and stays below user overlays
and text. Both neighbors must be photos; video overlap transitions remain deferred.
The additional render sequence is rebuilt when the selected crossfade structure
changes. Rebuilding/reuse and live outgoing style changes are handled explicitly.
All nonoverlapping crossfade windows share one additional video input, including
long photo sequences; a separate GPU stream is not allocated for every join.

Back easing uses a standard overshoot curve. Opacity and blur clamp at rendering;
pose/mask motion can overshoot. Trim/split retains raw sampled curve values and
partitions Back curves at extrema, preventing the overshoot from disappearing
when a cropped segment's endpoints match. Ordinary controls author opacity/blur
0–1, pose scale 0.1–4 and position 0–1. Derived keys may contain overshooting values;
the broader validation bounds retain those curves. At most 400 keys per layer
allow room for derived extrema during trimming.

```json
{
  "keys": [
    {"timeUs": 0, "opacity": 0, "blur": 0.7, "scale": 0.8, "easing": "back_out", "maskX": 0, "maskY": 0.5},
    {"timeUs": 600000, "opacity": 1, "blur": 0, "scale": 1, "maskX": 1, "maskY": 0.5}
  ]
}
```

Mask keys inherit the static mask coordinate for unspecified axes. A linear mask
at angle 0 moving X from 0 to 1 is a left-to-right wipe. Keep Mask follows layer
enabled for a reveal attached to the photo. Null mask coordinates in old keys
continue following the static mask. Frames/shadows are clipped by the shape mask
and share layer opacity/transform.

## Photo frames and point effects

Frame offers None, White border, Polaroid and Shadow presets. Border width, extra
bottom padding, colors, shadow opacity/softness and offsets remain editable.
Dimensions use design pixels at canvas height 720 and scale with the layer.
The shader creates the card outside the source rectangle and a soft box-shaped
shadow; no new full-size bitmap, imported border image or model is needed.
Frame fields survive moves between Video and Overlay and Undo/Redo.

```json
{
  "frame": {"border": 10, "bottom": 32, "color": "#FFFFFF", "shadowOpacity": 0.5, "shadowBlur": 16, "shadowX": 0, "shadowY": 8, "shadowColor": "#000000"},
  "pointEffects": [{"id": "hit-01", "preset": "shake", "timeUs": 2000000, "durationUs": 300000, "amount": 0.7, "phaseStart": 0, "phaseEnd": 1}]
}
```

Point effects use layer-local timeline microseconds. Quick 0.2/0.3/0.4-second
choices avoid splitting. Pick a chip to edit/remove a saved event, or New point
effect to add another. Effects combine with the full-clip filter/effect. Their
envelope returns to neutral outside the interval; phaseStart/phaseEnd preserve a
partial event when trimmed or split. Speed changes retime their start/end together.
Main-track events also appear on the Motion lane. Maximum: 100 events per layer.

## Editable text animations

- **Word reveal** shows complete words, retaining full layout and wrapping.
- **Slam** starts at 3× size, settles to 1× and adds a brief diminishing shake.
- **Count up** displays a numeric value interpolated from Count from to Count to.
  Decimal places, prefix and suffix are editable in Effects; the original text is
  retained when switching away from the animation. Counts can go down as well.

These are text entrance presets, not rendered video replacements. Existing font,
color, stroke, decoration, layout and editable timing remain available. Counter
formatting is locale-independent (decimal point); it updates the cached raster
only when the displayed value changes. Like other entrances, duration is capped
at half the text span. Counting finishes at the configured value and then holds.

```json
{
  "entrance": {"preset": "count_up", "durationUs": 800000},
  "counter": {"from": 0, "to": 123, "decimals": 0, "prefix": "", "suffix": " runs"}
}
```

## Blurred fill and sound pack v2

Choose a 16:9 canvas and Fit inside for a vertical recording. Blurred video fills
the bars using a cover-fitted, dimmable blurred copy of the current source frame,
behind the sharp fitted source. It follows each main clip and applies to export;
it is distinct from a timed generated background clip or source-blur keyframe.
Blur uses a bounded shader sampling kernel; it is not a multi-pass cinematic lens
blur. Disabled blur/frame/point branches avoid those extra sample operations.

```json
{"output": {"width": 1920, "height": 1080, "fps": 60, "ratio": "16:9", "cover": false, "fillMode": "blur", "blurFill": 0.6, "blurFillDim": 0.15}}
```

The sound library now has **13** cues. New IDs: `shutter`, `typing`, `boom`, `ding`,
`swoosh_up`, `crowd_cheer`, `bat_crack`. Five are unmodified CC0 WAVs from the local
motion project; cheer and bat crack are synthetic originals. Cheer is a crowd-like
wash, not a recording. Original six WAVs/IDs remain intact. The full pack is
1,007,816 bytes, mono 44.1 kHz PCM16, with exact durations/hashes in catalog.json.
Pack version is 2. Older projects retain their already imported cue copies.

All cues use the normal preview, insertion-at-playhead, gain, fade, timing and
export route. Nothing decodes the whole pack eagerly. Reproduction of the new pack:
`python tools/extend_sound_pack.py` using committed assets. First-time restoration
of the five copied files needs `--source PATH_TO_DATA_SFX`. Existing bytes are
checked before replacement. License/provenance is bundled in sounds/LICENSE.txt.

## Export/automation contract and validation

Use [the v15 field schemas](schemas/library-fields.schema.json) and
[the native library example](examples/native-library.json). These are additions to
the existing project, not an `assets[]`/`audio[]` wrapper; media remains in Source
records and independent audio in `music[]`. The example references the existing
native-assets.json fixture and omits optional neutral defaults.

Tests cover native-v14 migration, new-field validation and round trips, sampled
opacity/blur/masks, Back crop preservation, point timing/splits/retiming, photo
crossfade media graph, real text bitmaps, frame/point/blur/counter controls and
persisted edits. Desktop GLES checks compile the actual shader and test pixels
for frame/shadow, alpha, key blur, flash and fill. These do not replace handset
codec/GPU/performance testing. Export remains H.264/AAC SDR with the requested
size/rate; optional blur, extra compositing and changing text rasters add work.
