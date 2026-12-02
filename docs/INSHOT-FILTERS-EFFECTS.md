# Filters, effects, opacity and moving between tracks

Added in CutAgent 0.20.0, native project schema 14. Hyperframes remains deferred.

## Using the tools

Select a main clip or photo/video overlay. The toolbar and editing tabs expose
**Filters**, **Effects**, **Opacity**, **Mirror** and **Mask**. Choose a collection,
then a preset; changes save automatically. Filter and effect strength are
independent. One filter and one effect can run together on each clip/layer.
Effects cover that item's full duration; split it to affect only one part.
Animated effects need playback/seek to show their movement.

**Color** retains manual brightness, contrast, saturation, gamma and vignette,
and adds warmth, tint and fade. A main clip's opacity reveals the canvas color;
an overlay's opacity reveals the layers below. These controls do not mute audio.

**Mirror** offers whole-source horizontal/vertical flips and reflections of a
left/right/top/bottom half. **Mask** supports circle, rectangle, rounded rectangle,
linear and diamond with center, size, feather, angle and inversion. The new
"Mask follows clip/overlay" switch chooses local versus fixed canvas coordinates.

Styled, mirrored or masked photo overlays now use the same GPU shader path for
preview and export. Previously the lightweight cached-photo preview path bypassed
that shader. Plain photos still use the cheaper cache; switching routing rebuilds
the preview once when necessary. Subsequent shader parameter changes reuse the
native pipeline.

## Moving Video ↔ Overlay

Hold an imported media bar, then drag it vertically onto Video or Overlay. The
target group highlights and a floating bar follows the finger. An empty or folded
group header is also a drop target. Horizontal movement changes the drop time.
**To overlay / To video** toolbar buttons perform the same move at its existing
time without needing a drag.

- Video → Overlay replaces the old main-track clip with a muted background slot
  of equal length. The media becomes an overlay, retaining its trim, speed, audio
  settings, opacity, color/effect, mask, crop, geometry, motion keys and animations.
- Overlay → Video replaces footage in the selected time range; surrounding main
  clips are split as needed. It does not insert additional time. The old overlay
  is removed, so its audio is not duplicated. Undo restores the previous edit.
- Captions, other overlays/audio and total edit length stay at their existing
  times. A Default/first-clip canvas is fixed to its current pixel dimensions
  before the first transfer, preventing the new background from changing ratio.
- A drop near a main clip edge snaps to a valid boundary rather than leaving a
  source fragment shorter than 0.05 seconds. The nearest valid position is used.
  Very short clips or extreme transforms can require a different position/size.
  Generated background clips stay in Video. Transitions disconnected by a move
  are cleared; their original joins no longer exist.

## Offline catalog

**24 filter looks**, plus Original:

| Collection | Looks |
| --- | --- |
| Clean | Natural, Product clean, Bright, Vivid, Cricket punch |
| B&W | Black & white, Noir, Silver |
| Vintage | Sepia, Vintage, Retro, Film matte, Faded |
| Cinema | Cinema, Moody, Dramatic, Soft |
| Color | Warm, Cool, Golden, Sunset, Rose, Arctic, Emerald |

**22 effects**, plus None:

| Collection | Effects |
| --- | --- |
| Basic | Soft blur, Pixelate, Invert, Posterize, Duotone, Neon edges, Sketch |
| Retro | Glitch, RGB split, Film grain, Retro DV / VHS, Scanlines |
| Motion | Shake, Pulse, Zoom pulse, Flash |
| Light & lens | Lens distortion, Glass ripple, Light leak |
| Atmosphere | Snow, Rain, Confetti |

These are original shader implementations, not InShot assets or exact branded
preset copies. Blur/edges use a small neighborhood of samples. Noise/weather are
procedural and deterministic; no downloads, model inference or animation video
packs are required. Pulse/flash use a regular adjustable rhythm, not audio-beat
detection. Lens/glass and atmosphere effects are lightweight approximations, not
3D simulations. Filters/effects modify the selected source; they do not apply a
global adjustment layer over captions and other overlays.

## What “70%” covers

InShot's official pages name effect families, but do not publish a complete,
stable inventory of every regional/platform/paid filter. A percentage of that
entire catalog cannot be verified. For this release the practical checklist is
**16 of 20 selected core families (80%)**, shown below. This is a defined scope
for our editor, not a claim of 80% InShot feature or visual parity.

| Selected family | Coverage |
| --- | --- |
| Black-and-white / noir | Included |
| Warm / cool / color tint looks | Included |
| Vintage / sepia / retro looks | Included |
| Cinematic / dramatic grading | Included |
| Vivid / natural / clean product looks | Included |
| Matte / faded looks | Included |
| Blur / pixelation | Included |
| Glitch / RGB separation | Included |
| Noise / film grain | Included |
| Analog / VHS / scanlines | Included |
| Shake / pulse / zoom / flash | Included; no automatic beat analysis |
| Lens / glass distortion | Included; lightweight source distortion |
| Light leak | Included |
| Global edge / sketch / posterize / duotone | Included; not subject-aware |
| Weather | Included; simple rain and snow |
| Celebration | Included; simple confetti |
| AI body, clone, subject-outline effects | Deferred |
| Subject-tracked / automatic selective blur | Deferred |
| Temporal stop-motion / frame-history effects | Deferred |
| Ripped-paper / complex 3D effect packs | Deferred |

Official sources reviewed 22 October 2026:
[InShot website](https://inshot.com/) and
[InShot's developer listing on Google Play](https://play.google.com/store/apps/details?id=com.camerasideas.instashot&hl=en).
They advertise cinematic filters and families including glitch, noise, retro DV,
weather, celebration, lens, glass, blur and AI effects. The collection above is
our implementation choice for cricket reviews and product videos.

## Validation and limits

Tests cover catalog persistence/validation, native migration, cache-versus-shader
photo routing, source speed/trim/audio, cross-track drag and Undo, geometry and
mask-space preservation, caption timing and live auto-saving controls.
`python tools/check_video_shader.py` compiles the actual GLES2 shader in isolated
headless Edge/WebGL and checks pixels for grayscale, zero filter strength,
clip/overlay opacity, mask/invert alpha, mirror/flip, deterministic effects and
transition endpoints. Desktop SwiftShader is not an Android driver/codec test.

Native camera/video preview and hardware MP4 export still need handset acceptance,
especially with multiple video overlays, person segmentation or blur/edge effects.
