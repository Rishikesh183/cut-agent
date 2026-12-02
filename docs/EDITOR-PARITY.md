# Editing feature comparison and next steps

Reviewed 19 October 2026 against the current CutAgent code and official CapCut /
Alight Motion product documentation. This is a practical editing roadmap, not a
claim of full compatibility with their projects, effects or every platform tier.

Current follow-up: [0.20.0 filters/effects, opacity and cross-track moves](INSHOT-FILTERS-EFFECTS.md). The original audit below records the 0.19.0 baseline.

## Added in 0.19.0

- **21 offline transitions in four packs**, selected from the + between clips:
  Classic (black fade, white flash, zoom fade); Camera (pull back, four pushes,
  two spins, shake); Reveal (four wipes, iris, horizontal/vertical shutters);
  Stylized (soft blur, pixelate, RGB split). None removes the selected transition.
  Duration remains editable and clamped to the two adjacent clip lengths.
- **Mirror** in the main toolbar and clip/overlay tabs: horizontal and vertical
  flips plus reflected left/right/top/bottom halves. Main clips already supported
  these operations in separate settings; overlays now support them too.
- **Mask** in the toolbar and clip/overlay tabs: circle, rectangle, rounded
  rectangle, linear and diamond, with size, center, feather, angle and inversion.
  Main masks use canvas coordinates. Overlay masks use the overlay's own
  coordinates, move/scale/rotate with it and reveal underlying layers.
- **Text → Style → Add custom font**: import extracted TTF/OTF files up to 20 MB.
  My fonts is available to manual text and saved caption styles across projects.
  The selected file is validated, copied into private app storage and identified
  by its SHA-256. Reimporting identical bytes reuses the same entry. No font
  network service or recurring per-frame file reads are added.

The transitions are original GPU boundary effects through black/white, or a reveal
at the cut. They do not overlap/re-time two clips, crossfade audio or transition
the text/overlay stack. True overlapping cross dissolves and image-to-image wipes
remain a separate compositing task. Blur is a lightweight five-sample soft blur,
not motion-vector blur. Preview and MP4 use the same shader.

## Current coverage and remaining gaps

The CutAgent column comes from a source audit of this repository. Priorities below
are recommendations for short videos, cricket edits and memes; they are not
features silently scheduled for implementation.

| Editing area | CutAgent after this change | Useful remaining work |
| --- | --- | --- |
| Core timeline | Split, trim, copy, reorder, frame-aware zoom, shared tracks, Undo/Redo, automatic saving | Multi-selection, ripple/linked editing, track lock/hide and snapping toggle |
| Canvas and layers | Ratios, solid/gradient clips, movable/stretchable overlays, source crop, audio layers | Group/nested compositions, reusable scene templates |
| Mirror and shape masks | Available on main clips and overlays; feather/invert; diamond added | Freehand/Bezier masks, mask keyframes and tracked masks |
| Transitions | 21 presets in four offline packs, editable duration and audition | True overlapping dissolve/push, adjustable easing, apply to all joins, favorites |
| Speed | Constant 0.25–4× with matching source audio speed | Speed curves/ramps, reverse, freeze frame and pitch-preserving speed |
| Motion | Main-clip position/scale/rotation keys and easing; text/clip entrance/exit presets | Keys for overlay transforms, opacity, masks and color; editable Bezier graph |
| Compositing | Alpha/opacity, overlay ordering and shape masks | Multiply/screen/overlay blend modes, chroma key and adjustment layers |
| Background removal | Local person segmentation for clips/overlays | Arbitrary object selection, manual cleanup and motion tracking |
| Color | Brightness, contrast, saturation, gamma, vignette and a small preset set | Temperature/tint, HSL, curves, LUT import, scopes and saved looks |
| Text and captions | Editable wrapped/aligned text, bundled/custom fonts, short translated captions, word styles, SRT/TXT | Subtitle-file import, per-word timing editor, reusable user text presets |
| Audio | Volume/mute/fades, six bundled effects, selected-source M4A download | Waveforms, beat markers, recording voiceover, audio ducking, EQ/noise reduction |
| Finishing | H.264/AAC MP4, up to 60 fps, progress/cancel/share | Bitrate controls, HEVC/GIF/PNG sequence choices, HDR workflow |
| Portability | Private local projects and managed source/font copies | Portable project backup including fonts/media, restore and relink |
| Performance | Hardware codec preview, bounded active layers, shader effects and renderer recovery | Thumbnail/waveform caches, proxies and measured device performance profiles |

For the next editing-focused round I would prioritize **speed curves**, **overlay
keyframes + snapping**, then **blend modes/chroma key and true dissolves**. Those
unlock more common edits than a large catalog of near-duplicate presets.

## Storage, compatibility and device checks

Native project schema 13 adds overlay Grade/Mask fields and accepts strict custom
font IDs. Versions 1–12 migrate with default overlay settings and preserve existing
timing/geometry. Fonts are device library files under `files/fonts/`, not repeated
inside each project or Undo revision. Typeface objects are cached. Missing custom
files fall back to Roboto, with an inspector message; reimporting the same font
restores its ID. App updates keep this library; uninstalling/clearing app data
removes it. No library delete action is exposed that could break saved history.

Tests cover pack IDs, timing windows, persistence, deterministic transition poses,
overlay validation/migration and decoder reuse, live tool selection, font import,
duplicate/invalid/oversized file handling, fallback, and save/reopen behavior.
New GPU presets and mask edges still need visual checks on a physical phone;
host tests do not render those hardware frames.

## Sources used for the comparison

- [CapCut video editor](https://www.capcut.com/tools/online-video-editor): mirror,
  reverse and other core editor tools.
- [CapCut speed curves](https://www.capcut.com/tools/speed-ramp): curve presets and
  custom speed controls.
- [CapCut font support](https://www.capcut.com/resource/use-different-font-styles):
  custom TTF/OTF import.
- [Alight Motion official feature list](https://alightmotion.com/): grouping and
  masking, settings keyframes, custom timing curves, motion blur, export formats,
  project packages and custom fonts.
- [Alight Motion chroma key guide](https://guide.alightmotion.com/effects/chroma-key):
  color-key compositing and inversion.

Online product pages describe different mobile/web/desktop offerings. The gaps
above compare editing capabilities, not pricing or availability in a specific tier.
