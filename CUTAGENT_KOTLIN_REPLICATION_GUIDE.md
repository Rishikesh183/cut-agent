# CutAgent: native Android/Kotlin editor build guide

Revised **17 October 2026**. This guide replaces the Rust replication plan.

Build a **personal, local-first Android video editor in Kotlin**, with responsive
manual editing, hardware-assisted media processing and GPU effects. Prioritize
editing correctness and sustained device performance. Cricket analysis, highlight
selection, tracking and an AI editing agent come later.

This is an implementation handoff, not a claim that an Android app exists. The
current repository contains a Python/FastAPI + Next.js/React web editor. Its working
features, timeline semantics and regression lessons are the reference. The Kotlin
architecture and automatic person/background cutout below are new build work.

The full existing timeline JSON Schema is embedded in Appendix A. This document
can be given to another agent without the repository. No cloud backend, Rust
service, WebView editor or JavaScript runtime is required for the Android app.

## 1. Product decisions

- Android first: Kotlin, Jetpack Compose UI, on-device storage and rendering.
- One owner and personal use. Accounts, server scaling and collaboration are out
  of scope. Device resource management and lifecycle recovery are essential.
- Start with a measured **720p/30 preview** and **1080p/30 SDR export** baseline.
  These are proposed quality tiers, not guarantees on every handset. Enable
  higher preview quality or 60 fps only after capability checks and measurements.
- Aim for a responsive display-paced interface, including a 60 Hz playhead on a
  60 Hz display, even when video preview is 24/25/30 fps. UI and video have separate
  frame budgets. Repeated display frames do not turn 30 fps source into 60 fps motion.
- Preserve original media. Editing changes a versioned project, never its sources.
- Shape masks remain required. Automatic person/background cutout is confirmed
  scope, added after the fundamental compositor and export paths work.
- Optimize and validate each stage before adding a large effect catalog. Do not
  claim full CapCut/VN/Alight Motion parity or guaranteed real-time 1080p/60.

Kotlin is a suitable Android-first choice; Android documents its Kotlin-first
approach. This guide does not target iOS. An eventual iOS editor needs its own
AVFoundation/VideoToolbox/Metal integration; Kotlin alone does not supply that
media pipeline. [Android Kotlin guidance](https://developer.android.com/kotlin/first)

## 2. Hardware model and performance priorities

A phone normally has an integrated GPU as well as media hardware. MediaCodec
provides access to codecs, which may be hardware accelerated or software based.
Hardware decoding is different from GPU compositing: decoding H.264/HEVC does not
apply saturation, masks, text, transitions or motion keyframes. The encoder is
another resource, often sharing bandwidth and thermal limits with the decoder
and GPU. Check the actual codec, profile, size, bit depth and concurrent workload.
[MediaCodec](https://developer.android.com/reference/android/media/MediaCodec),
[codec information](https://developer.android.com/reference/android/media/MediaCodecInfo)

The intended fast path is:

```text
compressed source -> hardware decoder -> Surface/texture
                  -> GPU transforms/effects/compositing
                  -> display Surface for preview
                  -> encoder input Surface for export -> muxed MP4
```

Use surface-based handoff to avoid routine CPU readback and upload. This reduces
copies; it is not a promise that every driver performs literally zero internal
copies. CPU work handles scheduling, small matrices, timeline evaluation, audio
processing and UI. Do not loop over a full RGB frame in Kotlin for every effect.
Do not use Bitmap extraction or glReadPixels in the normal video frame path.
[SurfaceTexture behavior](https://developer.android.com/reference/android/graphics/SurfaceTexture)

Shaders process many fragments concurrently, but GPU work still consumes time,
memory bandwidth and power. A full-resolution blur, many overlapping translucent
layers or several video streams can exceed the frame budget. Extra passes,
overdraw, texture reads and synchronization stalls matter as much as shader length.

Priority order: correct output and audio timing; responsive input; bounded resource
use; sustained playback; better preview quality; then optional expensive effects.
Use algorithmic efficiency and measured bottlenecks before manual low-level rewrites.

## 3. Stack and dependency boundaries

| Responsibility | Android implementation proposal |
|---|---|
| App and UI | Kotlin, Jetpack Compose, ViewModel, StateFlow |
| Persistence | Room/SQLite transactions; project revisions and history |
| Canonical model | Kotlin models with kotlinx.serialization and explicit semantic validation |
| Standard media editing/export | AndroidX Media3 Transformer |
| Composition preview | Media3 CompositionPlayer behind an adapter; validate its experimental API |
| GPU effects | Media3 effects plus custom OpenGL ES shader programs |
| Decoder/encoder fallback integration | MediaCodec, Surface, MediaExtractor and MediaMuxer through a separate engine adapter |
| Sound | Media3 processors where sufficient; explicit PCM mixer/time processing for missing operations |
| Imports and sharing | Photo Picker, Storage Access Framework, ContentResolver, MediaStore |
| Long export | Durable app job record plus an Android-compliant execution/service strategy |
| Tests | Kotlin unit tests, Android instrumentation, decoded-frame/audio checks, device profiling |

Media3 Transformer already uses MediaCodec for video decoding/encoding and OpenGL
for graphical modifications. Build on it rather than treating Kotlin as a codec
implementation. Its components can be customized where required.
[Transformer overview](https://developer.android.com/media/media3/transformer)

**Important verified limitation:** the current Composition guide lists crossfading
video or audio tracks as unsupported. Do not assume building a Composition gives
this editor's transition catalog automatically. CompositionPlayer is experimental,
and its guide lists multi-video preview as still in active development. Multiple
visual sequences require the appropriate multi-input video graph, but configuring
that graph alone does not prove the needed features work in the chosen release.
Pin one tested Media3 version across modules, check its release/API docs at build
time, and encapsulate experimental calls. Do not copy examples from a different
version or imply API stability.
[Composition and limitations](https://developer.android.com/media/media3/transformer/composition),
[CompositionPlayer guide](https://developer.android.com/media/media3/transformer/compositionplayer)

Before committing the whole app to a backend, implement a short engine spike:

1. Hardware decode to a displayed texture, trim, crop and one shader.
2. Render two differently colored video inputs with independent source clocks and
   a 0.6-second crossfade; export it and verify the midpoint pixels and sound.
3. Add an alpha PNG, transformed text, music and keyframed scale in both paths.
4. Seek rapidly, loop, survive background/foreground and release/recreate surfaces.
5. Measure the real device while decoding two videos and encoding output.

Choose the smallest working extension: supported Media3 operations first, custom
GlEffect/GlShaderProgram and composition integration next, then an explicit
MediaCodec/EGL compositor backend for gaps that cannot be expressed in the pinned
Media3 build. Never pretend a single-input shader implements a two-input join.
The adapter contract must expose rendering capability gaps before an edit is saved.
[GlEffect](https://developer.android.com/reference/androidx/media3/effect/GlEffect),
[GlShaderProgram](https://developer.android.com/reference/androidx/media3/effect/GlShaderProgram)

Use OpenGL ES initially because it aligns with Media3's graphics path. Prefer
tested GLES 2-compatible math where practical; gate higher features by device
capability. Vulkan is a possible later optimization, not an initial requirement.
Do not add NDK/C++ unless profiling or a needed native model/runtime justifies it.
FFmpeg is optional for a demonstrated unsupported import/offline operation; it is
not the default Android preview loop. Review binary size, codecs and licensing
before bundling any native distribution. MoviePy/VapourSynth are not dependencies.

Track installed size, startup cost and native/model memory alongside frame time.
Do not bundle every codec library or segmentation model preemptively. Use only
needed ABIs/assets for the personal device, and make optional model acquisition
explicit. A small Kotlin codebase with an inefficient frame path can be slower
than a larger well-designed engine; dependency size and per-frame cost are separate
budgets. Prefer one measured implementation over overlapping media frameworks.

## 4. Architecture and ownership

```mermaid
flowchart TD
  UI[Compose editor and touch controls] --> VM[ViewModel: selection and drafts]
  VM --> EDIT[Pure Kotlin edit engine]
  EDIT --> DB[(Room: sources, projects, revisions, jobs)]
  DB --> SNAP[Immutable validated render snapshot]
  SNAP --> PLAN[Shared timing and effect plan]
  PLAN --> PREVIEW[Preview adapter and playback clock]
  PLAN --> EXPORT[Export adapter and offline frame clock]
  PREVIEW --> GPU[MediaCodec surfaces and GPU compositor]
  EXPORT --> GPU
  GPU --> DISPLAY[Display Surface]
  GPU --> ENCODE[Encoder Surface and MP4]
  INPUT[ContentResolver and managed source storage] --> GPU
  MASK[Background matte analysis and cache] --> GPU
```

The project is the source of truth. Render plans are derived, revision-specific
objects. Unsaved property drafts may override preview parameters, but export
captures a saved snapshot. A completed old analysis must not overwrite newer edits.

Keep thread ownership explicit:

- UI/application thread: Compose, user commands, documented player API calls.
- Engine scheduler: serialized timeline/seek commands and bounded state changes.
- GL thread: context, texture operations, framebuffers, shaders and GPU cleanup.
- Codec callbacks/engine workers: buffers and timestamped frames; respect the
  selected API's required threading model.
- IO/analysis workers: thumbnails, waveforms, imports and model inference.
- Database dispatcher: transactions; never hold a lock across codec/GL callbacks.

CompositionPlayer must be accessed on one application thread; using it does not
authorize calling its methods from arbitrary Dispatchers.Default jobs. Coroutines
help structure work, but do not make a GL context or player thread-safe.
[CompositionPlayer API](https://developer.android.com/reference/androidx/media3/transformer/CompositionPlayer)

Use bounded queues and clear ownership of every frame/texture. Returning a decoder
buffer or recycling a texture too early causes corruption; retaining everything
causes stalls or memory exhaustion. On device loss, cancellation, surface changes
and failures, release codecs, framebuffers, textures, players and file handles on
their required threads. Never allocate a second hidden engine for each effect.

## 5. Feature inventory to reproduce

These are existing web-editor features to preserve in the Android product. Their
existence in the web app is not evidence of mobile performance or Android completion.

### Projects, media and history

- Projects home, named edits, search, reopen, archive/restore and empty-draft filter.
- Delete one/all with confirmation showing the full affected count, including
  hidden/archived projects. Preserve outside originals and shared managed sources.
- Each change is a version within its project. Persistent Undo/Redo, optimistic
  revisions and one commit per completed gesture. New edits after Undo branch history.
- Bottom-center transient success toast, about 2.5 seconds. Errors/progress needing
  action remain visible until resolved; do not hide failed exports in a short toast.
- Video, audio and image imports, stream probing, thumbnails and proxies. Audio
  cover art must not make a music file appear to be an editable video stream.
- Hide decorative scroll indicators where desired while preserving scrolling,
  accessible controls, large touch targets and system accessibility behavior.

### Timeline and video

- One continuous ruler/playhead for the complete edit. 5.8 + 10 seconds is a
  15.8-second edit before transition overlaps, not two independent timelines.
- Select, reorder, tall drag trim handles, numeric trim, cut, split and delete.
- Actions target the selected video/asset/audio/text. Whole-edit trimming is an
  explicit separate target. Independent layers leave gaps when cut.
- Green video, purple transitions, teal animations, amber assets, blue audio,
  text strips and motion-key diamonds. Collapsible tracks do not disable content.
- Source in/out, speed 0.25-4x, contain/cover, focus, flips, rotation, mute/volume.
- Landscape, portrait and square output; default 1280x720, 720x1280 or 720x720.
- Reverse, independent boomerang return clips, silent freeze frames and segmented
  speed ramps. The original bounds reverse to 30 source seconds and ramps to 12
  pieces; do not promise unbounded reverse or continuous speed curves.
- Keep existing manual replay/punch-in commands if useful, but defer cricket
  templates and automatic sports understanding until core editing is reliable.

### Effects, transitions and motion

- Brightness, contrast, saturation, gamma, blur, sharpen, vignette; Original, Vivid,
  Cinematic, Black & white, Soft focus and High contrast presets.
- Reflected halves: left/right/top/bottom; separate geometric masks and cutout.
- Camera shake, glitch and impact flash with bounded strength.
- Cut plus 19 transitions: crossfade, fade black/white, wipe left/right, slide
  left/right, smooth left/right, zoom in, circle open, pixelize, whip left/right,
  zoom blur, blur dissolve, impact flash, glitch and camera shake.
- A + at each adjacent-clip boundary opens that transition. A separate purple
  strip identifies its affected interval. Remove restores a cut and total time.
- Independent audio-crossfade switch. A visual transition must work with it off.
- Motion keys per video: time, 10-400% scale, pan focus, rotation; linear, ease in,
  ease out, smoothstep and hold. Add/update/remove selected, individual/remove all.
- Existing-key changes preview and save; preserve pending numeric input while
  typing. 50% to 100% grows the picture; after the last key, hold pose, not playback.
- Independent In/Out pack: fade, four slides, zoom in/out, pop, bounce and spin
  left/right for video/text. Existing asset pack has fade, slides, pop and bounce.
- Teal animation windows are clickable and removable without deleting the owner.

### Assets, titles and audio

- Pictures including transparent PNG and video-over-video; independent timing,
  source in, speed, loop, volume, position, size, fit, opacity and source crop.
- Color/effects/mask controls, eight resize handles, rotation handle, dragging,
  explicit crop versus resize mode, stacking forward/backward. Touch adaptation
  must retain precise numeric controls and a one-gesture/one-version commit.
- Multiple text layers: content, timing, font, size, color, bold, outline,
  shadow/glow, opacity, rotation and dragging; independent text In/Out animations.
- Typewriter entrance can combine with a separate exit. Cache glyphs rather than
  repainting a whole bitmap on every frame. Fonts and unsupported glyphs are tested.
- Captions with word timing/styles are later optional analysis work. Existing
  title/caption ordering is captions above titles above image/video assets.
- Audio imports; independent source in, start/end, speed, loop, volume, mute,
  fades, ducking and Voice/Bass/Warm EQ. Clip/layer/master mute preserves volumes.
- Native export must include overlay audio when enabled. Preview omissions must
  be disclosed and resolved before claiming end-to-end audio parity.

## 6. Canonical project, timing and migrations

Use one canonical timeline for edits, Undo, preview and export. Appendix A is the
**existing version-1 JSON contract**; it is not a serialization of Media3 objects.
Keep Android URI/managed-file details in a source registry identified by source ID.
Use `@SerialName("in")` for source in-points in Kotlin. Reject unknown unsupported
schema versions, non-finite values, unexpected fields and invalid source ownership.

Use integer microseconds internally for clocks and media timestamps. Convert
version-1 numeric seconds at a defined boundary, with finite/range/overflow checks
and one documented rounding rule. Round-trip old projects within that tolerance.
Do not repeatedly round-trip floats each frame. Frame index alone cannot identify
variable-frame-rate timestamps, and 29.97 fps must not be treated as exactly 30.

| Time/space | Meaning |
|---|---|
| Source time | Original stream presentation timestamp normalized to the registered media origin |
| Clip local time | Output time after source trim/speed/reverse/freeze |
| Composition time | Absolute edit time including transition overlaps |
| Display time | Vsync/monotonic clock used to request presentation |
| Export time | Deterministic output-frame timestamp; independent of wall-clock speed |
| Mask/geometry coordinates | Declared source/layer/canvas space, not UI view pixels |

```text
clipDuration = (out - in) / speed
clipStart = previousEnd - incomingTransitionDuration
total = sum(clipDuration) - sum(incomingTransitionDuration)
sourceTime = in + localTime * speed                  # forward
sourceTime = out - localTime * speed                 # reverse, bounded to valid frames
sourceTime = freezeFrame                            # hold
```

Treat active ranges as half-open [start,end). At reverse/local zero or a seek to
the end, select the last valid source frame below the exclusive out-point; avoid
reading beyond the source. Loop audio/assets using the correct source span.
Normalize nonzero/negative container PTS consistently; do not lose A/V offsets.

Semantic validators, in addition to schema:

1. Unique nonempty IDs across tracks, valid project-owned sources, supported streams.
2. Clips retain at least 0.05 source seconds and fit the registered source range.
3. First clip is a cut of duration zero. Other transitions have positive overlap,
   at most 2 seconds and `min(currentDuration, previousDuration - previousIncoming)/2`.
4. Keys increase strictly within clip duration; scale 0.1-4, focus 0-1, rotation
   -180 to 180; finite numbers and `ease_end > ease_start`.
5. Timed layers have end > start, nonnegative start and end <= total + 0.001 seconds.
   Assets last at least 0.05 seconds; nonlooping media has enough source at its speed.
6. Crop retains at least 2% of both source dimensions; mask/effect fields obey ranges.
7. Original limits: 1,000 clips, 200 titles, 20,000 captions, 8 audio layers,
   32 assets and 20 motion keys per clip. These are data bounds, not a promise of
   simultaneous real-time rendering of 32 videos on a phone.
8. Version-1 dimensions are even: width 160-3840, height 160-2160, fps 12-60.
   Actual export additionally validates codec capability, alignment and resources.

Split copies the correct source/effect state, retains incoming transition only
on the first part, and preserves In/Out only at original outer edges. Trims crop
motion curves and animation windows. Reorder normalizes invalid joins. Video cuts
close gaps; independent-layer cuts leave gaps. Rebase source-linked text/captions
through retained intervals; clamp independent global layers to new duration.
Removing a transition preserves both source ranges and adds back its overlap time.

Use schema version 2 for genuinely new cutout/anchor fields. Version-1 projects
migrate with cutout disabled and legacy mask coordinates intact. Never silently
drop unsupported effect fields on import. Appendix A stays a faithful old contract.

### Version-1 interchange example

The source registry must contain `source-match` (at least eight video seconds),
`source-logo` (image), and `source-music` (audio). This example totals **7.5 seconds**:
four seconds + four seconds − 0.5 seconds overlap.

```json
{
  "schema_version": 1,
  "output": {"width":1280,"height":720,"fps":30,"fit":"contain"},
  "clips": [
    {
      "id":"clip-a","source_id":"source-match","in":0,"out":4,
      "speed":1,"volume":1,"muted":false,
      "transition":{"type":"cut","duration":0},
      "zoom":[
        {"time":0,"scale":0.5,"x":0.5,"y":0.5,"rotation":0,"easing":"ease_in_out"},
        {"time":2,"scale":1,"x":0.5,"y":0.5,"rotation":0}
      ],
      "entrance":{"preset":"fade","duration":0.4,"easing":"ease_out"},
      "exit":{"preset":"none","duration":0.4,"easing":"ease_out"}
    },
    {
      "id":"clip-b","source_id":"source-match","in":4,"out":8,
      "speed":1,"volume":1,"muted":false,
      "transition":{"type":"glitch","duration":0.5,"strength":0.6,
        "easing":"ease_in_out","audio_crossfade":false},
      "zoom":[]
    }
  ],
  "text":[{
    "id":"title-four","text":"FOUR!","start":0.5,"end":3.5,
    "position":"center","x":0.5,"y":0.75,
    "style":{"color":"#FFFFFF","font_size":42,"bold":true,"outline":2},
    "effects":{"preset":"none","duration":0.4,"opacity":1,"rotation":0},
    "entrance":{"preset":"pop","duration":0.4,"easing":"ease_out"},
    "exit":{"preset":"fade","duration":0.3,"easing":"ease_out"}
  }],
  "captions":{"enabled":false,"preset":"yellow","items":[]},
  "audio":[{
    "id":"music-a","source_id":"source-music","in":0,"start":0,"end":7.5,
    "speed":1,"loop":true,"volume":0.25,"ducking":true,"muted":false,
    "fade_in":0.5,"fade_out":0.5,"preset":"none"
  }],
  "assets":[{
    "id":"logo-a","source_id":"source-logo","in":0,"start":0.5,"end":3.5,
    "speed":1,"loop":false,"volume":0,"x":0.85,"y":0.15,
    "width":0.18,"height":0.18,"fit":"contain","opacity":1,
    "crop":{"left":0,"right":0,"top":0,"bottom":0},
    "entrance":{"preset":"fade","duration":0.35,"easing":"ease_out"},
    "exit":{"preset":"none","duration":0.35,"easing":"ease_out"}
  }],
  "muted": false
}
```

## 7. Smooth playback, seeking and timeline gestures

Use a single playback clock. During normal sound-enabled playback, derive output
position from the audio/player clock with monotonic interpolation between updates.
Use a monotonic clock when audio is absent, muted or deliberately unavailable.
Account for latency and discontinuities rather than running independent timers
for video, music, transitions and text.

Draw the playhead from the display frame callback and current clock projection.
Do not send a database write, decoder seek, timeline recomposition or thumbnail
regeneration on every display tick. Keep rapidly changing playhead drawing in a
small draw layer; ordinary controls update at a lower rate or on relevant changes.
Avoid rebuilding the full Composition for a slider change if the engine supports
updating the relevant shader parameter. Debounce rebuilds where it does not.

Touch scrubbing policy:

- User input immediately moves the visible playhead and updates requested time.
- Coalesce obsolete seek requests; process the latest requested destination.
- During dragging, show cached thumbnails/proxy frames if exact decode would lag.
  Label draft frames; release triggers a precise seek to the latest destination.
- Seek compressed media from a suitable preceding sync frame and decode forward
  to the target. Arbitrary frame access is not free on long-GOP video.
- Track request generations so an old decoder callback cannot replace a newer seek.
- Seek completion, surface readiness and resume intent are separate states. Do
  not strand playback at key B or restart playback when the user intended pause.
- Prefetch only the adjacent join/range with bounded decoders. Scrubbing to end
  retains the editable end key but displays the last valid frame.

Maintain one selection `{kind,id}` for video/asset/text/audio. Effect focus adds
owner/transition/key/animation edge; toolbar removal deletes the effect only.
Keep selection geometry above the composition, excluded from exports. Revalidate
selection after Undo/deletion. Distinguish move, crop, resize, rotate and mask modes.
Convert touch positions through the view-to-composition inverse transform,
including letterboxing, zoom and system insets; normalized media coordinates must
not depend on phone screen dimensions. Gesture cancellation restores its draft.

## 8. GPU compositor and effects

Compile a shared render plan containing source sampling, transforms, effect
parameters, alpha, stacking and timestamps. Preview/export can use different
resolution tiers but must evaluate the same timeline at the same composition time.
Exported content cannot be an animation applied only to a Compose View.

Suggested per-source path:

```text
decode/orientation -> semantic matte in oriented source coordinates
 -> source crop -> fit/reframe -> declared motion/flip/reflection transforms
 -> color/creative work -> legacy shape mask at its specified stage
 -> entrance/exit -> transition or layer composition -> titles/captions
```

The exact order depends on the owner and legacy contract in section 12. Do not
silently move masks or reorder color/alpha operations for a faster-looking result.
Use a tested common color/alpha convention. SDR first; import HDR through an
explicit supported tone-map path or reject with an explanation. Incorrectly
treating HDR/PQ/HLG as SDR is not a performance optimization. HDR editing and
tone-map support depend on Android version, decoder and graphics capability.
[Media3 supported formats and HDR](https://developer.android.com/media/media3/transformer/supported-formats)

Combine compatible brightness/contrast/saturation transforms into one pass, and
compose geometry matrices on CPU once per frame. Use a color matrix/LUT where
appropriate. Gamma, clipping and effect ordering can prevent arbitrary fusion.
Apply opacity and masks in a compatible pass when semantics allow it. Sample
source texture transforms correctly; SurfaceTexture's transform can change per
frame and must not be replaced with a hardcoded vertical flip.
[SurfaceTexture transforms](https://developer.android.com/reference/android/graphics/SurfaceTexture)

If implementing the low-level path, distinguish external decoder/OES textures
from ordinary 2D textures, and handle their conversion/sampling explicitly. Media3's
GlShaderProgram contract instead operates on 2D textures; follow that contract
when extending Media3 rather than mixing both ownership models. Respect texture
lifetime and GPU synchronization across producer/consumer threads and contexts.
Only share contexts/resources through a deliberate tested design; do not assume
two EGL contexts can access each other's objects automatically. A blocked encoder
must backpressure export without deadlocking the UI or leaking decoder buffers.
[GlShaderProgram texture contract](https://developer.android.com/reference/androidx/media3/effect/GlShaderProgram)

Pool framebuffer/texture resources by size/format with an explicit byte budget.
Reuse immutable images, fonts, glyph atlases, shader programs and effect uniforms.
Compile/prewarm required shaders outside playback-critical moments. Avoid sync
readbacks and unbounded offscreen buffers. Render only active layers/windows;
skip no-op effects and fully invisible layers. Image decoding uses target-aware
resolution, not full 40-megapixel bitmap allocation for a tiny sticker.

Blur uses a bounded separable/downsampled approximation where accepted; expensive
zoom/whip blurs use a fixed tap budget and reduced-resolution intermediate textures.
Document draft preview approximations and render export with the selected full
quality. A slower export must retain every requested effect and frame. Benchmark
pass fusion because extra complexity can hurt driver/compiler behavior.

Budget example, before driver overhead: one 1920x1080 RGBA8 texture is about
7.9 MiB. Eight are about 63 MiB; decoder/encoder buffers, offscreen passes, UI and
model memory are additional. Several 4K textures rapidly consume the budget.
Track GPU allocations as well as Java heap; GC cannot reclaim live GL resources.

## 9. Transitions and concurrent video

A transition takes two independently timed decoded inputs. At overlap start,
incoming local time is zero while outgoing is already near its end. Both input
frames need their own crop, motion, mask, animation and source sampling. Blend
the prepared inputs into one output. A sound crossfade alone is not a transition.

For normalized overlap progress u, optionally ease it, use mix(A,B,u) for crossfade.
Wipes use moving coverage; slides transform both inputs; fade black/white uses a
bounded color midpoint; circle open uses radial coverage; pixelize quantizes
sampling before blend. Creative transitions can use a pulse `sin(PI*u)^2`:

| Preset | GPU recipe |
|---|---|
| Whip left/right | Directional displacement plus bounded blur taps |
| Zoom blur | Centered scale and radial sampling/blend |
| Blur dissolve | Blur both sources, then blend |
| Impact flash | Blend with a bounded white pulse |
| Glitch | Time-varying scanline displacement and RGB offsets |
| Camera shake | Bounded oscillating translation around a blend |

Normalize sizes/aspect/color/time before blending. Same-source adjacent clips
must still show a visible glitch midpoint. Avoid undefined sampling outside bounds.
Separate purple transition strips show actual overlap positions and duration;
the + button addresses the adjacent boundary, not a random selected clip.

Decoder capacity is finite. getMaxSupportedInstances is only a hint, not a promise
that two particular streams plus an encoder will run together. Check and attempt
allocation safely; catch resource errors and downgrade/release prefetch before
retrying. A 4K/HEVC input may need a lower-resolution editing proxy even when a
single input decodes well. [Codec capabilities](https://developer.android.com/reference/android/media/MediaCodecInfo.CodecCapabilities)

Fallback order: use lower-resolution source proxies; reduce nonessential prefetch;
cache an exact overlap preview; if still unsupported, show a clear preview limit.
Export can stage exact intermediate clips/overlaps and assemble them sequentially
to fit decoder limits, at a storage/processing cost. Preserve timing/audio and avoid
an extra lossy encode where possible. Do not silently replace a transition with a
cut, or claim Media3 Composition currently handles crossfades automatically.

## 10. Keyframes, animation and text without per-frame bitmap work

Evaluate numeric keyframes at composition/clip time; send matrices/uniforms to
the compositor. Never create a new video file, bitmap or coroutine per keyframe
tick. Cache the current key interval; a seek performs a bounded interval search.
The same evaluator drives preview/export and any property readout.

```text
u = clamp((t - A.time) / (B.time - A.time), 0, 1)
linear(u) = u
easeIn(u) = u*u
easeOut(u) = 1 - (1-u)*(1-u)
smoothstep(u) = 3*u*u - 2*u*u*u
hold(u) = 0 before B, 1 at B
pose = A.pose + (B.pose - A.pose) * ease_A(u)
```

Before first key hold its pose; after last key hold its pose while source video
continues. Interpolate scale/pan/rotation using A's easing. Shrinking below 100%
must reveal the defined canvas background, not clamp scale to 1. Explicitly retain
legacy rotation interpolation; shortest-path angle interpolation would be a new
behavior. For partial trims, preserve the sampled easing subinterval:

```text
p = (ease(a+(b-a)*u) - ease(a)) / (ease(b) - ease(a))
```

Handle hold easing separately; guard numerically degenerate denominators. Validate
strictly increasing keys. Split/trim/reverse/speed changes must keep the correct
local output-time curve rather than reapplying a complete ease on each piece.

In/Out presets use local layer time, never wall-clock elapsed time since selection.
For video/text length L, bound requested edge duration d to L/2. For the existing
asset pack, bound by L divided by the number of active edges. Compute entrance
progress `ease(clamp(t/d,0,1))`, exit `ease(clamp((L-t)/d,0,1))`, r = 1-p.

| Preset | Required behavior |
|---|---|
| Fade | opacity p |
| Slide directions | opacity p, signed offset proportional to r |
| Pop | opacity p, scale 0.15 + 0.85p |
| Bounce | opacity p, scale max(0.1, p + 0.18*sin(3*PI*p)*(1-p)) |
| Zoom in | entrance 1-0.35r, exit 1+0.35r, opacity p |
| Zoom out | entrance 1+0.35r, exit 1-0.35r, opacity p |
| Spin left/right | opacity p, scale 0.35+0.65p, signed 180r degrees |

Compose both edges by multiplying alpha/scale and adding offsets/angles. Existing
video slides travel one canvas dimension; text slides travel 12% of it. Evaluate
only active edge windows; static middle sections retain cached resources.

Render styled text into cached textures or glyph atlases when content/style changes,
then transform/composite those textures. Use a tested Android text shaping/layout
path for Unicode, RTL, emoji, line wrapping and font fallback. Typewriter operates
on grapheme clusters rather than cutting surrogate pairs/combining marks. Its
revealed layout policy must be deterministic. Do not promise matching the old ASS
font pixels; preserve behavior and test Android fonts explicitly. Shadows/glows
should be cached where static. Selection handles are never burned into output.

## 11. Audio and synchronization

Keep audio sample time and video PTS on the same composition origin. Decode/mix
only needed streams; use bounded PCM buffers and exact sample counts with a
documented rounding policy. Preview may prioritize continuous audio and drop late
video frames; it must never change output time or introduce random sound cuts.

Implement clip/layer/master mute without overwriting volume. Match music/overlay
start/end, source in, speed, looping and fades. Time stretch and resampling are
different: declare whether speed preserves pitch, use a supported processor and
test it. EQ and ducking require PCM processing; do not assume a volume slider
implements them. Reverse is muted by default; freeze is silent.

With audio crossfade on, blend sound over the visual overlap. With it off, use
outgoing audio until overlap midpoint and incoming audio after it. Video transition
rendering is unchanged. Duck music against the intended base sound, smooth its gain
envelope and apply a limiter. Avoid allocation/IO/locks in real-time callbacks.
Test audio focus, interruptions, Bluetooth latency and route changes; pause/resume
from a coherent clock. If an engine feature is missing, surface it rather than
silently exporting an incomplete mix.

## 12. Masks, semantic cutout and edge cases

The following specification preserves the existing behavior and defines extensions. Preserve legacy shape-mask behavior
when importing version 1. Automatic cutout is new required work, and its inference
runtime/model remains a capability-tested choice rather than an installed feature.

### Masking specification and edge cases

This section specifies the existing geometric masking feature and the confirmed
next scope: **shape masks plus automatic person/background cutout**, selected by
the user on 17 October 2026. The automatic-cutout subsection is a proposed build
contract. Polygon drawing, correction brushes, animated mask paths, tracking,
external video mattes and person cutout are not implemented in the current app.
Do not report a proposed feature as working until its render path is verified.

#### Supported controls and persisted data

Masks belong to the selected main-video clip or image/video asset, under
`effects.mask`. Reflection is a separate `effects.mirror` setting. Editing either
must preserve the other. Selecting No mask disables coverage masking while
retaining the owner's other effects and geometry; it does not delete the layer.

```json
{
  "mirror": "left",
  "mask": {
    "shape": "circle",
    "size": 0.8,
    "x": 0.5,
    "y": 0.5,
    "feather": 0.03,
    "angle": 0,
    "invert": false
  }
}
```

This is an effects-object fragment, not a whole timeline. Fill other effects with
their documented defaults. Controls and ranges:

| Field | Contract |
|---|---|
| shape | none, circle, rectangle, rounded_rectangle, linear |
| size | 0.05–1; default 1 |
| x / y | Normalized center, 0–1; default 0.5 / 0.5 |
| feather | 0–0.25 of the smaller mask-surface dimension; default 0 |
| angle | Degrees, −180–180; default 0 |
| invert | Boolean; default false |
| mirror | Separate: none, left, right, top, bottom |

Circle uses the **smaller pixel dimension** for its diameter, so it remains a
circle in a landscape or portrait surface. Rectangle uses width and height times
`size`, so its aspect follows the surface. There is currently no independently
adjustable ellipse or rectangle width/height. Linear split is a half-plane:
center and angle position its boundary, and `size` has no effect. Rotation of a
circle also has no visible effect. Do not present these inactive controls as
broken behavior. With `shape: none`, inversion and feathering have no effect.

#### Coordinate spaces and transform order

Preserve the following existing distinction explicitly; do not silently make
one JSON mask mean different things in preview and export:

| Owner | Current mask coordinate space | Consequence |
|---|---|---|
| Main video | Output canvas after fit/reframe, motion keys, clip rotation and effects, before clip In/Out animation | A fixed mask reveals different source content as the footage pans/zooms underneath it |
| Asset | Local asset surface after source crop, fit/pad, reflection and color work, before asset rotation and entrance/exit motion | Mask follows that asset when the asset moves, rotates or scales |

For assets, mask X/Y refers to the **fitted asset box**, including any transparent
contain padding, not uncropped source pixels. Asset rotation rotates the image and
its completed mask together; `mask.angle` rotates only the mask boundary inside
that box. Main-video clip rotation happens before its mask. This is the current
rendering contract, not an assumed universal editor convention.

Main-video In/Out animation subsequently transforms the already-masked canvas.
Consequently a slide/pop/spin entrance moves or scales that completed mask too,
even though ordinary scale/pan motion keys move footage underneath it. The Kotlin
renderer must preserve or explicitly redesign this ordering; it cannot treat all
animation controls as interchangeable transform stages.

If we later want a source-attached mask on main video, or a screen-fixed mask over
an asset, introduce an explicit coordinate-space option and a migration. That is
an open design choice; the current schema has no `mask_space` or anchor field.

#### Coverage mathematics for the Kotlin GPU renderer

Use actual mask-surface dimensions W/H in pixels. Translate the pixel to the
normalized mask center, then rotate into mask-local coordinates:

```text
dx = X - W*x; dy = Y - H*y; theta = angle*PI/180
u = dx*cos(theta) + dy*sin(theta)
v = -dx*sin(theta) + dy*cos(theta)

circle distance = min(W,H)*size/2 - sqrt(u*u + v*v)
rectangle distance = min(W*size/2 - abs(u), H*size/2 - abs(v))
linear distance = -u

rounded rectangle:
  radius = min(W,H)*size*0.15
  qx = abs(u) - W*size/2 + radius
  qy = abs(v) - H*size/2 + radius
  distance = radius - length(max([qx,qy],0)) - min(max(qx,qy),0)

if feather == 0:
  coverage = distance >= 0 ? 1 : 0
else:
  coverage = clamp(0.5 + distance/(min(W,H)*feather), 0, 1)
if invert: coverage = 1 - coverage
```

`shape: none` returns coverage 1 directly. Feather uses a finite signed-distance
ramp, not a free-standing Gaussian blur. The boundary is at coverage 0.5 when
feather is nonzero. Avoid division by zero and compute before converting alpha to
integer pixels. Clip sampling to the finite image/layer extent.

Reflection changes sampled image coordinates first: reflecting left uses
`min(X,W-X-1)`; right uses `max(X,W-X-1)`, with analogous Y formulas for top/bottom.
Mirror source alpha with the color samples. Masking then limits the reflected
result. Reflection is not a second mask and should not automatically invert one.

#### Transparency, compositing and export

- **Asset:** final alpha is source alpha × mask coverage × layer opacity ×
  entrance/exit opacity. Masking cannot make an already transparent PNG pixel
  opaque. Outside an asset mask, underlying composition remains visible.
- **Main video:** the current renderer multiplies RGB by coverage and uses opaque
  alpha; masked-out regions become black. It does not reveal an earlier main-video
  clip or create an independent transparent main-video track.
- Preserve the original alpha channel across color filters that discard alpha:
  split it out, process RGB, merge alpha back, then multiply by mask coverage.
- Keep transparent padding during overlay rotation/fit. Do not rotate against a
  black rectangle before alpha composition. Avoid dark/white fringes from mixing
  straight and premultiplied alpha representations.
- Normal MP4/H.264 export is an opaque final composition. Transparent holes reveal
  layers *inside that composition*; this is not a transparent-video export feature.
- Masks apply only during the owner's active timeline range, including looping,
  reversed and frozen footage. They change video coverage, not audio volume.
- Combine masks with transitions, motion, and In/Out by the stated transform order.
  A transition must blend already-normalized main clips, including their masks.

#### Editor behavior and removal

The original web controls live under Studio's mask/reflection controls for video
and the asset Mask tab. The Android inspector should expose equivalent behavior. Select owner → edit draft → Apply adjustments/asset changes → one
versioned save. Undo/Redo restores the complete mask. Duplicate/split copies mask
settings to the resulting owner pieces; trimming and reordering preserve them.
Resetting or removing a mask sets its shape to none and preserves color effects,
reflection, text/audio, media source, motion keys and timing unless the user chose
a broader Reset effects action explicitly.

On-canvas mask-center/edge handles would be a useful extension, but the existing
asset resize/crop handles are **not mask handles**. Do not label them as such.
The original web asset preview approximates feathering with canvas blur; its
main-video live compositor lacks full mask parity. These are known web limitations
to improve in Android. Implement the same coverage shader and coordinate rules
for GPU preview and export. A draft quality tier may approximate feather sampling,
but cannot show an unmasked video under active controls. Mobile mask gestures must
use the same normalized coordinates as export.

#### Edge-case acceptance matrix

| Case | Required outcome |
|---|---|
| Portrait, landscape or square output | Circle stays circular; normalized centers stay consistent with the declared space |
| Mask extends past an image edge | Clip to the finite surface; do not wrap pixels or grow the output canvas |
| Contain padding versus cover crop | Evaluate on the documented fitted surface; preserve transparent padding |
| Feather 0 or maximum | Hard boundary without NaN/division; bounded soft falloff without coverage outside 0–1 |
| Invert + feather | Inverted coverage complements the original, including the soft boundary |
| Source PNG already partly transparent | Multiply alpha; never replace existing alpha with mask alpha |
| Layer opacity 0 | Entire asset disappears; changing its mask cannot restore visibility |
| Rotated/cropped/mirrored asset | Preview and export use the same order; no opaque rectangle around rotated content |
| Main clip has scale/pan/rotation keys | Fixed output-space mask with moving footage, as specified above |
| Circle angle or linear size changes | No visual change by definition; disable/explain those controls |
| Reverse, freeze or loop | Source frame changes correctly while static mask ownership/space stays consistent |
| Clip or asset split/trim/reorder | Preserve mask parameters and owner semantics, with unique resulting IDs |
| Overlapping assets | Only the masked asset changes coverage; other layers retain their masks and stacking |
| Removing the mask | Restore full coverage without deleting owner or resetting unrelated effects |
| Transition involving masked clips | Video coverage participates in the visual blend; audio stays independently controlled |
| Save, reload, Undo/Redo | Identical mask values and composition; no UI-only mask state |

Verify with a contrasting checkerboard base and a semi-transparent colored asset.
Decode pixels at the center, outside, hard boundary and feather ramp. Check both
normal and inverted masks, plus contain/cover and a rotated asset. Use image-content
assertions, not just successful FFmpeg exit status or a screenshot of controls.

#### Automatic person/background cutout: confirmed next scope

Provide an independent **Cutout** control for a selected main-video clip or
image/video asset. Keep the geometric Mask controls available. Removing either
operation must preserve the other, along with timing, keyframes and color work.
Audio and text do not receive person-cutout controls.

The following are proposed defaults for the other agent to implement and test:

| Control | Proposed behavior |
|---|---|
| Off | No semantic coverage change; preserve saved cutout settings for re-enabling |
| Keep people / Remove background | Retain the predicted person foreground |
| Keep background / Remove people | Complement person coverage within the source extent; leaves transparent person-shaped holes |
| Target | All visible people initially; offer a selected-person mode only with an inference adapter that supports stable instance selection |
| Edge adjustment | Bounded shrink/expand and feather controls, with reset; define units in source pixels or a documented normalized source dimension |
| Inspection | Composite, grayscale matte and contrasting/checkerboard background views |
| Disable / Remove cutout | Disable keeps editable settings; Remove resets only cutout to Off |

Removing people does **not** reconstruct the background behind them. Inpainting
would be a separate feature. A person model also does not promise to retain a bat,
ball, wicket, helmet grille, transparent glasses or every held object. Explain
this beside the preview rather than silently advertising a general object mask.

**General-editor proposal:** start with All visible people and make the target
explicit. Selecting one person requires stable identity through movement and
occlusion; do not silently choose the largest person or switch targets. Retaining
held objects requires corrections or a supported object-selection capability.
Sports-specific identity/equipment behavior is deferred until basic editing works.

##### Source attachment, time and alpha

Generate semantic mattes in the decoded, display-oriented **source frame space**,
after honoring source rotation/pixel-aspect metadata and before user crop, fit,
reflection, motion keys and layer rotation. Define that orientation once so
portrait phone footage cannot be rotated twice. Apply every subsequent geometric
transform to RGB and matte together. A source-attached cutout follows the person;
it is independent of the legacy geometric mask's per-owner coordinate space.
Color grading must not alter the input used to identify the person.

Use a grayscale coverage matte P in [0,1], retaining soft edges when the chosen
model provides them. Keep-people coverage is P; keep-background coverage is 1-P
inside the finite source frame. Outside it, coverage remains zero in either mode.
For an asset, the effective alpha after mapping both coverages to the same layer
surface is:

```text
effective_alpha = source_alpha * semantic_coverage * shape_coverage
                  * layer_opacity * animation_opacity
```

Never complement the final source alpha: that would make transparent padding
opaque. Reflection must reflect semantic coverage as well as RGB and source alpha.
Apply foreground edge-color decontamination, if supported, without destroying soft
alpha; agree on straight versus premultiplied representation across compositing.
Background colors must not bleed into hair after a contrasting background change.

The current main-video pipeline resolves masked-out regions to black. For the
first cutout implementation, preserve this default and preview it honestly. To
show a replacement background, composite a transparent cutout asset over the
underlying footage/background, or explicitly implement a background stage below
the main video. Adding an asset above an opaque black main clip does not put it
behind the person. Replacement-background ordering must be designed and tested
before presenting a main-clip Replace background button. MP4 export remains an
opaque composition; alpha export is separate scope.

Match mattes by **source presentation timestamp**, not timeline time or an assumed
constant frame rate. Reuse the existing source-time mapping for trims, speed,
reverse, freeze frames and asset looping. A frozen frame uses its frozen matte;
a reversed clip samples mattes in reverse source order. Frame selection and
resampling rules must agree with decoded video, including variable-frame-rate
footage. Transition inputs each carry their own synchronized cutout; blend the
completed inputs as already specified, with audio handled independently.

##### Inference, jobs and cache contract

Keep inference behind an on-device Kotlin inference adapter. Its contract accepts
source frames with timestamps and returns coverage plus provenance. Record whether
the adapter
supports images, video temporal state, soft matting, multiple instances and
correction prompts. Do not show unsupported controls. Model/runtime selection is
still open: benchmark candidates on the actual hardware, check redistribution
licenses and choose a working CPU path before promising GPU speed or fine hair.

Run analysis as a cancellable background job with progress and bounded memory.
Process long videos in chunks; include required temporal context and discard
duplicate boundary outputs. Reset temporal state at camera cuts. Random seeking
must load computed mattes or rebuild from a known checkpoint; it must not reuse
unrelated recurrent state. Model loading/inference must not block editor input.

Persist cutout settings in the timeline, and keep generated matte files in a
derived-artifact store, not embedded in timeline JSON. A cache key must include:

- Source content digest, selected stream, orientation and decode/time mapping.
- Model and weights digest, inference configuration and processing resolution.
- Target identity/selection, edge processing and any correction revision.
- Processed source timestamp range and artifact-format version.

Store an indexed mapping of source timestamps to matte frames, dimensions and
validity. Use a lossless grayscale/alpha representation with documented range and
precision; do not encode coverage through a lossy display-video path that changes
edge values. Avoid a separate color/gamma transform on coverage. Define one
resampling policy for low-resolution inference mattes and use it in both renderers.
Preview and export must reference the same inference result, or an explicitly
marked draft/final pair with deterministic settings and a visible readiness check.

Reordering, splitting, duplicating and changing playback speed can reuse matching
source mattes. Retargeting, changing model settings or replacing source content
invalidates affected results. Trimming may require more source coverage; it must
never stretch the last available matte across missing frames. Undo/Redo restores
settings and artifact references without rerunning an already cached analysis.
Deleting a project must preserve artifacts still referenced by another project.

Use the existing persistent-job and revision/conflict patterns. A completed old
job may populate its cache, but cannot overwrite newer target settings. Persist
analysis inputs so restarts can report cancellation/failure correctly. Cancellation
cleans partial temporary output and publishes no half-written ready artifact.
Local inference is the default; an unavailable model, insufficient memory or an
unsupported accelerator must produce a recoverable error. Document any initial
model download. Do not silently upload video or substitute a remote provider.

##### Editor, correction and schema boundaries

Show Not analyzed, Queued, Processing, Ready, Stale or Failed per selected cutout.
Let users cancel/retry and remove it. Before a matte is ready, show the original
with a clear pending indicator; never make a missing result look like a successful
cutout. Export must wait for the requested range or fail with an actionable message;
it must not silently export original uncut footage. Keep the last valid preview
while a new draft is processing, visibly marked as an earlier result.

Correction brushes are a **proposed follow-on**, not an existing freehand mask
editor. If included, provide separate Restore foreground and Erase foreground
modes, stroke undo, clear corrections, and an explicit source-frame/range scope.
Specify whether strokes are hard overrides or inference prompts. A correction on
one frame must not propagate through the whole clip or through a cut without an
explicit propagation/tracking operation. In Keep background mode, label correction
actions in terms of the person matte to avoid reversed brush semantics. Until
corrections are built, offer disabling cutout or using a geometric mask; do not
claim that shape masks alone can restore a bat to a semantic matte.

Introduce this feature through an explicit **timeline schema version 2**, migrating
version 1 with cutout disabled. A proposed `effects.cutout` object should hold mode,
target selection, model/config identity, edge settings and a derived-artifact
reference; its exact serialized contract must be finalized with validation and
fixtures before implementation. Do not overload `effects.mask.shape`, and do not
persist transient progress/error UI state in the timeline. Do not modify the
version-1 schema embedded in this guide to imply support that the existing app
does not have. Update Kotlin serialization models, validation, preview, rendering
and migration as one change. An older app must reject unsupported version 2 clearly rather than
discard cutout settings and save a broken version 1 project.

##### Automatic-cutout acceptance cases

| Case | Required outcome |
|---|---|
| Image versus video asset | Correct still coverage; video coverage follows each source frame |
| Hair, motion blur, glasses and thin edges | Inspect soft coverage against contrasting backgrounds; document model limits |
| Fast bowling/batting motion | No stale silhouette from another timestamp; assess temporal flicker and trailing edges |
| Bat, ball, stumps or loose equipment | No person-only retention promise; provide a clear correction/unsupported path |
| Several players and umpire | All-people mode is explicit; selected-person mode never silently changes identity |
| Occlusion, leaving/re-entering frame | No invented opaque person; selected-identity loss is surfaced where relevant |
| Hard camera cut or random seek | Reset temporal state; no previous-shot matte or ghosting |
| Similar clothing/background colors | Expose poor results honestly; allow inspection, retry or removal |
| Transparent PNG and inverted cutout | Original alpha stays transparent, including padding |
| Portrait metadata, crop, mirror, rotate, pan/zoom | RGB and source-attached matte stay aligned throughout |
| Variable frame rate, speed, reverse, freeze, loop | Source timestamps match; no independently advancing mask clock |
| Shape mask plus person cutout | Coverage multiplies; removing either preserves the other |
| Transition between cutout clips | Both video inputs retain their own mattes throughout the overlap |
| Model missing, cancelled job, partial cache, out of memory | Recoverable status; no false Ready or silent uncut export |
| Split, Undo/Redo, reload, duplicated source | Stable settings and safe cache reuse, with no lost artifact references |

Test timing, composition and cache behavior first with synthetic known mattes.
These tests do not prove segmentation quality. Separately inspect representative
person footage for hair, blur, occlusion and camera cuts, and later the user's
cricket footage. Record the hardware, model, inference size and measured processing
rate before making performance claims. Judge decoded preview/export pixels and
motion over time, not just whether inference returned a file.

#### Remaining decisions to discuss before extending the contract

Scope is confirmed: **shape masks plus automatic person/background cutout**.
The source-attached cutout and defaults above are implementation proposals; these
remaining choices should be resolved explicitly:

1. **Subject selection:** all people initially, one selected person, or a person
   plus held objects with correction tools? Person segmentation alone cannot promise
   the latter two behaviors.
2. **Geometric-mask anchor:** keep the existing per-owner coordinate spaces, or add explicit
   source/layer/canvas attachment choices?
3. **Time:** static per-owner mask, independent mask start/end, animated parameters,
   or tracked paths? None of the latter fields currently exist in the schema.
4. **Composition:** one mask per owner, or multiple masks combined by union,
   intersection/subtraction? The current schema has one geometric mask.
5. **Direct editing:** should gestures resize the image, crop the source, or edit
   the mask boundary? Make the mode explicit so one gesture cannot do all three.
6. **Output:** ordinary composited MP4 only, or a separately specified alpha-capable
   export? Do not promise transparency from the existing MP4 preset.

Document the chosen answer before adding fields; update validation, defaults,
preview, native rendering, versioning/migration and acceptance fixtures together.
Preserve the existing static shape-mask contract while building the new cutout
capability. Label unimplemented controls and unresolved choices clearly; the
confirmed scope does not authorize silently changing legacy mask coordinates or
claiming tracking, inpainting, correction brushes or alpha export already exist.

## 13. Adaptive quality, thermals and resource policy

Personal use removes server-scale needs; it does not remove memory pressure,
storage exhaustion, battery/thermal limits, codec contention or process death.
There is no way to guarantee other apps/system load will never affect playback.
Adapt deliberately and keep the user informed.

Use measured preview tiers, for example:

| Tier | Proposed preview behavior |
|---|---|
| Normal baseline | Proxy up to 720p, up to 30 fps; measured active-layer/effect budget |
| High | 1080p and/or up to 60 fps only where source, display and sustained device tests permit |
| Reduced | 540p/360p proxy, 24/30 fps where appropriate, cheaper marked preview blur |
| Overloaded | Cached frames/overlap preview, reduced analysis/prefetch; keep touch and playhead responsive |
| Severe sustained thermal pressure | Save state, stop optional analysis; offer pause/cooling and controlled export cancellation/restart |

These values are initial policy candidates, not universal thresholds. Maintain
a rolling window of frame render time, dropped/late frames, A/V error, codec queue
depth and memory. Use hysteresis and a recovery interval so tiers do not oscillate.
Lowering the display target alone does not reduce source decode cost: use suitable
proxies or a lower-resolution decode path. Never alter saved edits or export quality
because preview adapted. Export advances by output timestamps at whatever wall-clock
speed is sustainable, with backpressure instead of dropping requested frames.

Observe PowerManager thermal status when supported; use thermal headroom behind
API-level checks. Its value is a thermal severity/headroom estimate, not CPU degrees
or an exact time until shutdown. Unsupported readings/NaN are valid states. Current
Android guidance says not to query headroom more often than once every 10 seconds.
Use a single polling owner and also respond to callbacks. Do not invent a CPU
temperature threshold from battery temperature.
[Android Thermal API guidance](https://developer.android.com/games/optimize/adpf/thermal)

Prefer reducing optional work before stopping playback: suspend thumbnails,
segmentation and speculative decode; reduce preview resolution; constrain effect
passes. Warn about sustained pressure or an actual pause, rather than interrupting
for every transient late frame. Do not promise pausing and resuming a partially
encoded export unless the chosen engine supports it correctly. A safe first
implementation can cancel/discard partial output and restart the captured job.
Do not hold encoder/decoder resources indefinitely while waiting for cooling.

Only one export/analysis-heavy task runs by default. During export, release idle
preview codecs or intentionally use cached preview. Segmentation competes for
memory/GPU/CPU; schedule it separately from interactive playback. Handle memory
trim signals by evicting caches and releasing idle resources. Keep editable project
state on disk before sacrificing ephemeral caches.

## 14. Imports, proxies, caches and storage

Use Photo Picker for visual media and SAF/OpenDocument for audio/other supported
files. Persist URI permission when the provider/flow allows it, or copy into managed
storage with user-visible progress. A URI is not a filesystem path. Handle cloud
providers, unknown size, nonseekable descriptors, revoked access and files changed
outside the app. Original external sources are never deleted by project cleanup.
[Photo Picker and access persistence](https://developer.android.com/training/data-storage/shared/photopicker)

Register source MIME, real streams, dimensions, orientation, sample aspect, frame
timing, color/HDR metadata, duration and content identity. Attached music cover art
is not a primary video stream. Support formats through the actual installed codec
path; a filename extension is not proof of decodability. Distinguish unsupported,
corrupt, missing and temporarily unavailable media.

Create aspect-correct proxy video with a stable mapping back to source PTS and
crop bounds. Keep audio timing coherent; do not bake padded 16:9 black bars into
every portrait source and then accidentally crop the padding as content. Consider
shorter GOPs for seek responsiveness, balanced against size and encoder cost.
Preview proxies never replace original-resolution export inputs without explicit
user choice. Cached exact effect previews are tied to project revision and settings.

Generate timeline thumbnails/waveforms asynchronously in visible-range batches.
Coalesce requests during fast scrolling. LRU caches have byte budgets; generation
jobs have cancellation and bounded queues. Cache keys include source identity,
processing version, size/orientation/time policy and relevant settings. Evict
regenerable artifacts first; keep sources and active export staging protected.

Before export, estimate output/staging space and handle ENOSPC during processing.
Stage privately and publish only valid complete output. When saving to MediaStore,
use the appropriate pending/publish flow; on failure remove incomplete entries.
On app restart, reconcile orphan temporary files and interrupted jobs safely.

## 15. Persistence, lifecycle and export

Room entities should cover projects, sources, project-source references, timeline
versions, monotonically increasing revisions, jobs and derived-artifact references.
Keep the history cursor separate from the revision token. Save in one transaction:
check expected revision, validate, skip no-op versions, drop branched redo, append
history and increment revision. Undo/Redo also increments revision. Rename/archive
metadata must not create duplicate projects. Handle shared source/artifact reference
counts when deleting one/all projects; reject deletion while related work is active.

Export captures immutable timeline/settings/source identities. Later edits cannot
change an ongoing job. Preview results carry revision and renderer/settings identity;
stale previews do not impersonate the current edit. Persist queued/running/completed/
failed/cancelled jobs and actionable failures; do not claim restartable frame-level
export unless a validated checkpoint format actually exists.

Media3 Transformer is the first export adapter for supported plans. Reuse the same
effect implementations or a tested equivalent GPU plan. For custom codec export,
feed frames to encoder input Surface with explicit presentation timestamps, drain
encoded output while producing input, handle output-format changes before muxer
track startup, preserve PTS ordering, drain EOS for all tracks, and finalize the
muxer. An encoder Surface alone does not implement audio muxing or a timeline.

An export frame at index n is evaluated at its rational output timestamp, not
System.nanoTime elapsed since export began. Offline processing may take several
wall-clock seconds per frame and must still produce the intended duration and
all frames. Implement bounded backpressure; do not run preview's frame-dropping
policy in export. Validate codec-reported alignment/size/profile/rate and actual
encoder initialization; no hardcoded assumption that every even resolution works.

Use H.264/AAC SDR MP4 as the compatibility-first preset. Set bitrate/quality by
measured encoder behavior; the old libx264 CRF 20 has no direct universal MediaCodec
equivalent. Only offer HEVC/HDR/60 fps when supported and tested. Export settings
show the actual output if a device requires an explicit accepted fallback.

Long exports need an Android-compliant foreground execution strategy, with
notification/progress/cancel and durable job metadata. WorkManager alone is not a
guarantee of unlimited uninterrupted codec time. Android's mediaProcessing
foreground-service type has version/target-specific requirements and limits; the
current documentation describes a shared six-hours-per-24-hours limit under normal
circumstances. Verify the applicable platform/target rules, start eligibility,
permissions and timeout callback handling. Stop service and release resources on
completion/cancel/failure. Do not classify export as media playback simply to bypass
rules. [Foreground-service types](https://developer.android.com/develop/background-work/services/fgs/service-types)

Screen rotation/backgrounding may recreate the UI without recreating the project
or duplicating its export. Separate render-job ownership from an Activity. Release
and restore preview surfaces through lifecycle callbacks; reconstruct from saved
state after process death. Use a wake lock only when needed and scoped to active
work, with cleanup. Never promise an app can prevent OS process termination.

## 16. Suggested modules and source mapping

```text
app/                  Compose screens, navigation, lifecycle/service integration
core-model/           serializable timeline, source IDs, schema migrations
core-editing/         validation, placements, keyframes, trim/split/rebase commands
data/                 Room, managed media, URI access, caches, job repository
engine-api/           render plan, preview/export adapter and capability contracts
engine-media3/        Composition/Transformer/CompositionPlayer integration
engine-gl/            shaders, transforms, masks, transitions, text textures
engine-codec/         only required low-level codec/EGL/muxer gaps
audio/                mixer/processors, speed/fades/EQ/ducking, clock mapping
analysis-cutout/      optional model adapter, source-PTS mattes, correction cache
benchmark/            reproducible playback/export/device profiling scenarios
```

These are responsibility boundaries; consolidate Gradle modules if build complexity
outweighs benefit. No HTTP server is required. UI calls repositories/use cases and
engine adapters. Optional future AI can call the same validated edit commands.

If the current source is available, reuse behavior from:

| Existing references | Port as |
|---|---|
| backend/app/timeline.py; docs/timeline.schema.json | Kotlin contract, defaults, semantic validation |
| frontend/src/lib/timeline-edits.ts, layer-edits.ts, creative-edits.ts | Pure editing mutations and source/global rebasing |
| frontend/src/lib/effects.ts, clip-animations.ts, timeline-effects.ts | Motion/preset math and derived effect tracks |
| backend/app/render.py, compositor.py, visual_filters.py, creative.py | Effect ordering and native-output reference fixtures, not Android subprocess architecture |
| backend/app/clip_animation.py, text_animation.py, text_render.py | In/Out semantics and text regression fixtures |
| frontend/src/components/use-preview-video.ts, video-compositor.tsx | Seek/source-clock regression lessons, rewritten for Android surfaces |
| backend/app/repository.py, storage.py, project_deletion.py | Transaction/history/deletion behavior in Room |
| scripts/make_sample.py, make_eval_fixtures.py | Fixture recipes; generate reference test media on the development machine |

The prior web server's /api endpoints and Ollama environment variables are not an
Android runtime requirement. The Android app must open, edit and export offline
without running Python, Rust, a development server or an AI model.

## 17. Ordered implementation and performance gates

1. **Device/engine spike:** record actual handset/Android/SoC/RAM/storage, codec
   capabilities and GL support. Prove the two-input decode/shader/export path
   described in section 3. Pick a tested minSdk (26 is a proposed starting product
   choice, not a hardware guarantee), current appropriate target and pinned versions.
2. **Model/storage:** Kotlin schema/semantic validators, microsecond mapping,
   Room projects/history/revisions, URI imports and source identity. Test migrations.
3. **Basic editor:** one continuous timeline, cut/trim/split/reorder, mute, precise
   seek/playback and simple hardware-assisted export. Prove 5.8 + 10 = 15.8 seconds.
4. **Performance baseline:** measure 720p/30 sustained playback, seek latency,
   UI frame pacing, memory and export on a real phone. Establish cache/proxy budgets.
5. **Compositor/layers:** crop/fit/rotate, alpha assets, text, independent audio and
   selection-specific controls. Shared preview/export output fixtures are required.
6. **Motion:** 10-400% keys and In/Out pack with numerical and pixel checks. Add
   animation/keyframe tracks and removal; verify repeated scrubbing and Undo.
7. **Transitions:** boundary +, purple overlap track, two-source visuals and
   independent audio behavior. Prove fallback for constrained decoder resources.
8. **Effects/shape masks:** fuse simple color passes, add bounded blur/creative
   presets and exact mask math. Confirm geometry/alpha order and inverse coverage.
9. **Mobile robustness:** adaptive tiers, thermal/memory handling, background
   export, process death, interruption and storage failure. Validate long sessions.
10. **Automatic cutout:** choose/benchmark a compatible model, add version-2
    migration, PTS-aligned artifact jobs and GPU matte composition. Correctness
    and temporal-quality tests precede any promise of live inference.
11. **Polish:** full text animation controls, EQ/ducking and remaining format gaps;
    accessibility, share/export UX, import/reopen and deletion recovery.
12. **Later:** captions, optional AI command adapter and cricket-specific analysis.
    Do not delay manual-editor correctness behind sports recognition work.

At every gate, implement real saved behavior and real exported media. A gallery,
fake progress bar or animated UI overlay is not a working render engine. If one
unsupported effect forces a different export backend, resolve it before expanding
the catalog. Do not add parallel heavy subsystems to hide a fundamental timing bug.

## 18. Verification and profiling plan

Use generated patterns, timestamped moving grids, tones, transparent logos and
known mattes. Existing development-machine FFmpeg can create/decode fixtures;
shipping it inside Android is not required. Add real licensed/consented human
footage for cutout quality; synthetic tests alone cannot prove segmentation.

| Regression | Required verification |
|---|---|
| Combined edit | 15.8-second duration for 5.8 + 10; continuous audio/video and one ruler |
| Layer targeting | Trim/Cut/Split/Delete changes only selected media; effect focus removes only effect |
| Transition | 0.6-second overlap reduces duration by 0.6; removal restores it; midpoint pixels visibly mix/displace both sources |
| Audio switch | Visual transition works with crossfade disabled; audio follows midpoint-cut policy |
| Motion | Linear 50%-100% has 75% midpoint; pose holds after B while video advances |
| Cropped easing | Trimming preserves sampled curve; no discontinuity or newly restarted ease |
| Rapid seek | Last destination wins after old callbacks; end-key edits never freeze decoder |
| Animation | In/Out independent for video/asset/text; typewriter + exit and tiny windows work |
| Alpha/geometry | Transparent source, masks, contain padding, mirror and rotation agree in preview/export |
| Text | Multiple layers, supported Unicode/RTL/graphemes, font fallback and style reload |
| Sound | Clip/layer/master mute; source in/speed/loop/fades; EQ/ducking; no accumulated sync drift |
| Snapshot/history | Export old revision while editing; Undo/reload restores exact effects; no duplicate projects |
| Source quirks | VFR, nonzero PTS, portrait metadata, HEVC/HDR handling, album art and revoked URI |
| Resource contention | Two decoders + encoder + assets; allocation failures trigger declared fallback |
| Lifecycle | Rotation, background/foreground, screen off policy, audio interruption and process restart |
| Failure | Low space, cancellation, corrupt media, codec error, lost surface and thermal pressure clean up safely |
| Offline | New edit through completed shareable export needs no server/model connection |

Measure on a physical phone; emulator success is not codec/performance evidence.
Profile cold/warm seeks and caches separately. Record source codec/profile, input
and output size/fps, active streams, effect passes, quality tier, device temperature
status, Android/app/library versions and battery/charging condition.

Collect p50/p95/p99 UI frame and GPU/render times, late/dropped preview frames,
audio discontinuities/A-V offset, seek-to-visible latency, managed/native/GPU memory,
cache size, export duration and failures. Use Android Studio profilers/Perfetto and
repeatable scenarios; do not infer performance from a single successful export.
Initial goals (to revise after measurement): responsive UI within the display's
frame budget, stable 30 fps baseline when supported, bounded memory over a 10-20
minute mixed session and no sync drift across joins. At 60 Hz a UI frame has about
16.67 ms; 30 fps video has about 33.33 ms. They are different pipelines/budgets.

Compare decoded frame content and sound at selected composition timestamps, with
documented codec/color tolerances. Preview may use a marked approximation; output
duration, geometry, ordering and effect windows must agree. A changed file hash
or successful codec exit is not sufficient evidence.

Prior web verification was 112 backend + 23 frontend checks in the last complete
run, followed by a short-text regression bringing defined backend checks to 113
and focused checks passing. These historical results are not new Android tests.
No Kotlin app or Android device benchmarks were run to write this guide.

## 19. Deferred features and honest limits

- No accounts, cloud scaling, collaboration, iOS implementation or Rust backend.
- No guarantee all combinations run at 1080p/60, or that other apps cannot affect
  performance. The fallback policy is part of the editor, not a hidden defect.
- Automatic cutout is required new work; frame-by-frame real-time inference,
  perfect hair and equipment retention are not promised. Analyze/cache first.
- Polygon/brush masks, mask tracking, inpainting, alpha-video export, multiple
  geometric masks and selected-person identity tracking need explicit contracts.
- No automatic wicket/ball recognition or cricket-quality claims now.
- HDR, reverse, advanced speed curves, fonts and uncommon formats each need
  measured device support and clear limitations. Do not label slow motion as
  optical-flow interpolation unless actually implemented.

## 20. Receiving-agent instruction

> Build a native, personal Android video editor in Kotlin and Jetpack Compose.
> Use Media3 and MediaCodec surface paths with GPU effects, verifying multi-input
> transition capability early. Preserve the canonical timeline and editing behavior;
> use one shared timing/effect plan for preview and export. Separate display-paced
> UI from video decode/render timing. Bound memory, decoder concurrency, effect
> passes and analysis work; adapt preview quality to measured load and thermal
> state without changing the saved edit. Implement versioned projects, precise
> seeks, layers/audio/text, keys, transitions, animations and shape masks before
> semantic cutout. Prove native export and lifecycle recovery on the actual phone.
> Add cached person/background cutout with explicit schema migration. Defer AI and
> cricket recognition. Label unsupported operations and approximations honestly.
> Pin dependencies and run real device/output checks; do not substitute UI mockups.

## Appendix A: existing version-1 timeline JSON Schema

This is the original editor's generated schema, retained unchanged as the import
and parity reference. Section 6 supplies additional semantic checks. New cutout
fields require a version-2 contract/migration; Android source registry fields and
transient engine state do not belong inside this legacy schema.

```json
{
  "$defs": {
    "AssetAnimation": {
      "additionalProperties": false,
      "properties": {
        "preset": {
          "default": "none",
          "enum": [
            "none",
            "fade",
            "slide_left",
            "slide_right",
            "slide_up",
            "slide_down",
            "pop",
            "bounce"
          ],
          "title": "Preset",
          "type": "string"
        },
        "duration": {
          "default": 0.35,
          "maximum": 3,
          "minimum": 0.05,
          "title": "Duration",
          "type": "number"
        },
        "easing": {
          "default": "ease_out",
          "enum": [
            "linear",
            "ease_in",
            "ease_out",
            "ease_in_out"
          ],
          "title": "Easing",
          "type": "string"
        }
      },
      "title": "AssetAnimation",
      "type": "object"
    },
    "AssetCrop": {
      "additionalProperties": false,
      "properties": {
        "left": {
          "default": 0,
          "maximum": 0.98,
          "minimum": 0,
          "title": "Left",
          "type": "number"
        },
        "right": {
          "default": 0,
          "maximum": 0.98,
          "minimum": 0,
          "title": "Right",
          "type": "number"
        },
        "top": {
          "default": 0,
          "maximum": 0.98,
          "minimum": 0,
          "title": "Top",
          "type": "number"
        },
        "bottom": {
          "default": 0,
          "maximum": 0.98,
          "minimum": 0,
          "title": "Bottom",
          "type": "number"
        }
      },
      "title": "AssetCrop",
      "type": "object"
    },
    "AssetLayer": {
      "additionalProperties": false,
      "properties": {
        "id": {
          "maxLength": 100,
          "minLength": 1,
          "title": "Id",
          "type": "string"
        },
        "source_id": {
          "maxLength": 100,
          "minLength": 1,
          "title": "Source Id",
          "type": "string"
        },
        "start": {
          "default": 0,
          "minimum": 0,
          "title": "Start",
          "type": "number"
        },
        "end": {
          "exclusiveMinimum": 0,
          "title": "End",
          "type": "number"
        },
        "in": {
          "default": 0,
          "minimum": 0,
          "title": "In",
          "type": "number"
        },
        "speed": {
          "default": 1,
          "maximum": 4,
          "minimum": 0.25,
          "title": "Speed",
          "type": "number"
        },
        "loop": {
          "default": false,
          "title": "Loop",
          "type": "boolean"
        },
        "volume": {
          "default": 0,
          "maximum": 2,
          "minimum": 0,
          "title": "Volume",
          "type": "number"
        },
        "x": {
          "default": 0.5,
          "maximum": 1,
          "minimum": 0,
          "title": "X",
          "type": "number"
        },
        "y": {
          "default": 0.5,
          "maximum": 1,
          "minimum": 0,
          "title": "Y",
          "type": "number"
        },
        "width": {
          "default": 0.35,
          "maximum": 1.5,
          "minimum": 0.03,
          "title": "Width",
          "type": "number"
        },
        "height": {
          "default": 0.35,
          "maximum": 1.5,
          "minimum": 0.03,
          "title": "Height",
          "type": "number"
        },
        "fit": {
          "default": "contain",
          "enum": [
            "contain",
            "cover"
          ],
          "title": "Fit",
          "type": "string"
        },
        "opacity": {
          "default": 1,
          "maximum": 1,
          "minimum": 0,
          "title": "Opacity",
          "type": "number"
        },
        "crop": {
          "$ref": "#/$defs/AssetCrop"
        },
        "effects": {
          "$ref": "#/$defs/ClipEffects"
        },
        "entrance": {
          "$ref": "#/$defs/AssetAnimation"
        },
        "exit": {
          "$ref": "#/$defs/AssetAnimation"
        }
      },
      "required": [
        "source_id",
        "end"
      ],
      "title": "AssetLayer",
      "type": "object"
    },
    "AudioTrack": {
      "additionalProperties": false,
      "properties": {
        "id": {
          "title": "Id",
          "type": "string"
        },
        "source_id": {
          "title": "Source Id",
          "type": "string"
        },
        "in": {
          "default": 0,
          "minimum": 0,
          "title": "In",
          "type": "number"
        },
        "start": {
          "default": 0,
          "minimum": 0,
          "title": "Start",
          "type": "number"
        },
        "end": {
          "exclusiveMinimum": 0,
          "title": "End",
          "type": "number"
        },
        "volume": {
          "default": 0.25,
          "maximum": 2,
          "minimum": 0,
          "title": "Volume",
          "type": "number"
        },
        "ducking": {
          "default": true,
          "title": "Ducking",
          "type": "boolean"
        },
        "muted": {
          "default": false,
          "title": "Muted",
          "type": "boolean"
        },
        "speed": {
          "default": 1,
          "maximum": 4,
          "minimum": 0.25,
          "title": "Speed",
          "type": "number"
        },
        "loop": {
          "default": true,
          "title": "Loop",
          "type": "boolean"
        },
        "fade_in": {
          "default": 0,
          "maximum": 10,
          "minimum": 0,
          "title": "Fade In",
          "type": "number"
        },
        "fade_out": {
          "default": 0,
          "maximum": 10,
          "minimum": 0,
          "title": "Fade Out",
          "type": "number"
        },
        "preset": {
          "default": "none",
          "enum": [
            "none",
            "voice",
            "bass",
            "warm"
          ],
          "title": "Preset",
          "type": "string"
        }
      },
      "required": [
        "source_id",
        "end"
      ],
      "title": "AudioTrack",
      "type": "object"
    },
    "Caption": {
      "additionalProperties": false,
      "properties": {
        "id": {
          "title": "Id",
          "type": "string"
        },
        "text": {
          "maxLength": 1000,
          "minLength": 1,
          "title": "Text",
          "type": "string"
        },
        "start": {
          "minimum": 0,
          "title": "Start",
          "type": "number"
        },
        "end": {
          "exclusiveMinimum": 0,
          "title": "End",
          "type": "number"
        },
        "position": {
          "default": "bottom",
          "enum": [
            "top",
            "center",
            "bottom"
          ],
          "title": "Position",
          "type": "string"
        },
        "style": {
          "$ref": "#/$defs/TextStyle"
        },
        "x": {
          "anyOf": [
            {
              "maximum": 1,
              "minimum": 0,
              "type": "number"
            },
            {
              "type": "null"
            }
          ],
          "default": null,
          "title": "X"
        },
        "y": {
          "anyOf": [
            {
              "maximum": 1,
              "minimum": 0,
              "type": "number"
            },
            {
              "type": "null"
            }
          ],
          "default": null,
          "title": "Y"
        },
        "effects": {
          "$ref": "#/$defs/TextEffects"
        },
        "entrance": {
          "$ref": "#/$defs/ClipAnimation"
        },
        "exit": {
          "$ref": "#/$defs/ClipAnimation"
        }
      },
      "required": [
        "text",
        "start",
        "end"
      ],
      "title": "Caption",
      "type": "object"
    },
    "CaptionTrack": {
      "additionalProperties": false,
      "properties": {
        "enabled": {
          "default": false,
          "title": "Enabled",
          "type": "boolean"
        },
        "preset": {
          "default": "clean",
          "enum": [
            "clean",
            "yellow",
            "bold"
          ],
          "title": "Preset",
          "type": "string"
        },
        "items": {
          "items": {
            "$ref": "#/$defs/Caption"
          },
          "maxItems": 20000,
          "title": "Items",
          "type": "array"
        }
      },
      "title": "CaptionTrack",
      "type": "object"
    },
    "Clip": {
      "additionalProperties": false,
      "properties": {
        "id": {
          "maxLength": 100,
          "minLength": 1,
          "title": "Id",
          "type": "string"
        },
        "source_id": {
          "maxLength": 100,
          "minLength": 1,
          "title": "Source Id",
          "type": "string"
        },
        "in": {
          "default": 0,
          "minimum": 0,
          "title": "In",
          "type": "number"
        },
        "out": {
          "exclusiveMinimum": 0,
          "title": "Out",
          "type": "number"
        },
        "speed": {
          "default": 1,
          "maximum": 4,
          "minimum": 0.25,
          "title": "Speed",
          "type": "number"
        },
        "volume": {
          "default": 1,
          "maximum": 2,
          "minimum": 0,
          "title": "Volume",
          "type": "number"
        },
        "focus_x": {
          "default": 0.5,
          "maximum": 1,
          "minimum": 0,
          "title": "Focus X",
          "type": "number"
        },
        "focus_y": {
          "default": 0.5,
          "maximum": 1,
          "minimum": 0,
          "title": "Focus Y",
          "type": "number"
        },
        "transition": {
          "$ref": "#/$defs/Transition"
        },
        "zoom": {
          "items": {
            "$ref": "#/$defs/ZoomKeyframe"
          },
          "maxItems": 20,
          "title": "Zoom",
          "type": "array"
        },
        "effects": {
          "$ref": "#/$defs/ClipEffects"
        },
        "reverse": {
          "default": false,
          "title": "Reverse",
          "type": "boolean"
        },
        "freeze_frame": {
          "anyOf": [
            {
              "minimum": 0,
              "type": "number"
            },
            {
              "type": "null"
            }
          ],
          "default": null,
          "title": "Freeze Frame"
        },
        "muted": {
          "default": false,
          "title": "Muted",
          "type": "boolean"
        },
        "entrance": {
          "$ref": "#/$defs/ClipAnimation"
        },
        "exit": {
          "$ref": "#/$defs/ClipAnimation"
        }
      },
      "required": [
        "source_id",
        "out"
      ],
      "title": "Clip",
      "type": "object"
    },
    "ClipAnimation": {
      "additionalProperties": false,
      "properties": {
        "preset": {
          "default": "none",
          "enum": [
            "none",
            "fade",
            "slide_left",
            "slide_right",
            "slide_up",
            "slide_down",
            "zoom_in",
            "zoom_out",
            "pop",
            "bounce",
            "spin_left",
            "spin_right"
          ],
          "title": "Preset",
          "type": "string"
        },
        "duration": {
          "default": 0.4,
          "maximum": 3,
          "minimum": 0.05,
          "title": "Duration",
          "type": "number"
        },
        "easing": {
          "default": "ease_out",
          "enum": [
            "linear",
            "ease_in",
            "ease_out",
            "ease_in_out"
          ],
          "title": "Easing",
          "type": "string"
        }
      },
      "title": "ClipAnimation",
      "type": "object"
    },
    "ClipEffects": {
      "additionalProperties": false,
      "properties": {
        "brightness": {
          "default": 0,
          "maximum": 1,
          "minimum": -1,
          "title": "Brightness",
          "type": "number"
        },
        "contrast": {
          "default": 1,
          "maximum": 3,
          "minimum": 0.2,
          "title": "Contrast",
          "type": "number"
        },
        "saturation": {
          "default": 1,
          "maximum": 3,
          "minimum": 0,
          "title": "Saturation",
          "type": "number"
        },
        "gamma": {
          "default": 1,
          "maximum": 3,
          "minimum": 0.3,
          "title": "Gamma",
          "type": "number"
        },
        "blur": {
          "default": 0,
          "maximum": 20,
          "minimum": 0,
          "title": "Blur",
          "type": "number"
        },
        "sharpen": {
          "default": 0,
          "maximum": 2,
          "minimum": 0,
          "title": "Sharpen",
          "type": "number"
        },
        "vignette": {
          "default": 0,
          "maximum": 1,
          "minimum": 0,
          "title": "Vignette",
          "type": "number"
        },
        "rotation": {
          "default": 0,
          "maximum": 180,
          "minimum": -180,
          "title": "Rotation",
          "type": "number"
        },
        "flip_horizontal": {
          "default": false,
          "title": "Flip Horizontal",
          "type": "boolean"
        },
        "flip_vertical": {
          "default": false,
          "title": "Flip Vertical",
          "type": "boolean"
        },
        "mirror": {
          "default": "none",
          "enum": [
            "none",
            "left",
            "right",
            "top",
            "bottom"
          ],
          "title": "Mirror",
          "type": "string"
        },
        "mask": {
          "$ref": "#/$defs/Mask"
        },
        "creative": {
          "default": "none",
          "enum": [
            "none",
            "camera_shake",
            "glitch",
            "flash"
          ],
          "title": "Creative",
          "type": "string"
        },
        "strength": {
          "default": 0.5,
          "maximum": 1,
          "minimum": 0,
          "title": "Strength",
          "type": "number"
        }
      },
      "title": "ClipEffects",
      "type": "object"
    },
    "Mask": {
      "additionalProperties": false,
      "properties": {
        "shape": {
          "default": "none",
          "enum": [
            "none",
            "circle",
            "rectangle",
            "rounded_rectangle",
            "linear"
          ],
          "title": "Shape",
          "type": "string"
        },
        "size": {
          "default": 1,
          "maximum": 1,
          "minimum": 0.05,
          "title": "Size",
          "type": "number"
        },
        "x": {
          "default": 0.5,
          "maximum": 1,
          "minimum": 0,
          "title": "X",
          "type": "number"
        },
        "y": {
          "default": 0.5,
          "maximum": 1,
          "minimum": 0,
          "title": "Y",
          "type": "number"
        },
        "feather": {
          "default": 0,
          "maximum": 0.25,
          "minimum": 0,
          "title": "Feather",
          "type": "number"
        },
        "angle": {
          "default": 0,
          "maximum": 180,
          "minimum": -180,
          "title": "Angle",
          "type": "number"
        },
        "invert": {
          "default": false,
          "title": "Invert",
          "type": "boolean"
        }
      },
      "title": "Mask",
      "type": "object"
    },
    "OutputSettings": {
      "additionalProperties": false,
      "properties": {
        "width": {
          "default": 1280,
          "maximum": 3840,
          "minimum": 160,
          "multipleOf": 2,
          "title": "Width",
          "type": "integer"
        },
        "height": {
          "default": 720,
          "maximum": 2160,
          "minimum": 160,
          "multipleOf": 2,
          "title": "Height",
          "type": "integer"
        },
        "fps": {
          "default": 30,
          "maximum": 60,
          "minimum": 12,
          "title": "Fps",
          "type": "integer"
        },
        "fit": {
          "default": "contain",
          "enum": [
            "contain",
            "cover"
          ],
          "title": "Fit",
          "type": "string"
        }
      },
      "title": "OutputSettings",
      "type": "object"
    },
    "TextEffects": {
      "additionalProperties": false,
      "properties": {
        "preset": {
          "default": "none",
          "enum": [
            "none",
            "fade",
            "pop",
            "bounce",
            "slide_up",
            "typewriter",
            "neon"
          ],
          "title": "Preset",
          "type": "string"
        },
        "duration": {
          "default": 0.4,
          "maximum": 3,
          "minimum": 0.05,
          "title": "Duration",
          "type": "number"
        },
        "opacity": {
          "default": 1,
          "maximum": 1,
          "minimum": 0,
          "title": "Opacity",
          "type": "number"
        },
        "rotation": {
          "default": 0,
          "maximum": 180,
          "minimum": -180,
          "title": "Rotation",
          "type": "number"
        }
      },
      "title": "TextEffects",
      "type": "object"
    },
    "TextOverlay": {
      "additionalProperties": false,
      "properties": {
        "id": {
          "title": "Id",
          "type": "string"
        },
        "text": {
          "maxLength": 1000,
          "minLength": 1,
          "title": "Text",
          "type": "string"
        },
        "start": {
          "minimum": 0,
          "title": "Start",
          "type": "number"
        },
        "end": {
          "exclusiveMinimum": 0,
          "title": "End",
          "type": "number"
        },
        "position": {
          "default": "top",
          "enum": [
            "top",
            "center",
            "bottom"
          ],
          "title": "Position",
          "type": "string"
        },
        "style": {
          "$ref": "#/$defs/TextStyle"
        },
        "x": {
          "anyOf": [
            {
              "maximum": 1,
              "minimum": 0,
              "type": "number"
            },
            {
              "type": "null"
            }
          ],
          "default": null,
          "title": "X"
        },
        "y": {
          "anyOf": [
            {
              "maximum": 1,
              "minimum": 0,
              "type": "number"
            },
            {
              "type": "null"
            }
          ],
          "default": null,
          "title": "Y"
        },
        "effects": {
          "$ref": "#/$defs/TextEffects"
        },
        "entrance": {
          "$ref": "#/$defs/ClipAnimation"
        },
        "exit": {
          "$ref": "#/$defs/ClipAnimation"
        }
      },
      "required": [
        "text",
        "start",
        "end"
      ],
      "title": "TextOverlay",
      "type": "object"
    },
    "TextStyle": {
      "additionalProperties": false,
      "properties": {
        "color": {
          "default": "#FFFFFF",
          "pattern": "^#[0-9A-Fa-f]{6}$",
          "title": "Color",
          "type": "string"
        },
        "font_size": {
          "default": 42,
          "maximum": 180,
          "minimum": 12,
          "title": "Font Size",
          "type": "integer"
        },
        "bold": {
          "default": true,
          "title": "Bold",
          "type": "boolean"
        },
        "outline": {
          "default": 2,
          "maximum": 8,
          "minimum": 0,
          "title": "Outline",
          "type": "integer"
        },
        "font_family": {
          "default": "Arial",
          "enum": [
            "Arial",
            "Georgia",
            "Courier New"
          ],
          "title": "Font Family",
          "type": "string"
        },
        "shadow": {
          "default": 1,
          "maximum": 12,
          "minimum": 0,
          "title": "Shadow",
          "type": "number"
        },
        "glow": {
          "default": 0,
          "maximum": 8,
          "minimum": 0,
          "title": "Glow",
          "type": "number"
        }
      },
      "title": "TextStyle",
      "type": "object"
    },
    "Transition": {
      "additionalProperties": false,
      "properties": {
        "type": {
          "default": "cut",
          "enum": [
            "cut",
            "crossfade",
            "fade_black",
            "fade_white",
            "wipe_left",
            "wipe_right",
            "slide_left",
            "slide_right",
            "smooth_left",
            "smooth_right",
            "zoom_in",
            "circle_open",
            "pixelize",
            "whip_left",
            "whip_right",
            "zoom_blur",
            "blur_dissolve",
            "impact_flash",
            "glitch",
            "camera_shake"
          ],
          "title": "Type",
          "type": "string"
        },
        "duration": {
          "default": 0,
          "maximum": 2,
          "minimum": 0,
          "title": "Duration",
          "type": "number"
        },
        "strength": {
          "default": 0.6,
          "maximum": 1,
          "minimum": 0,
          "title": "Strength",
          "type": "number"
        },
        "easing": {
          "default": "ease_in_out",
          "enum": [
            "linear",
            "ease_in",
            "ease_out",
            "ease_in_out"
          ],
          "title": "Easing",
          "type": "string"
        },
        "audio_crossfade": {
          "default": true,
          "title": "Audio Crossfade",
          "type": "boolean"
        }
      },
      "title": "Transition",
      "type": "object"
    },
    "ZoomKeyframe": {
      "additionalProperties": false,
      "properties": {
        "time": {
          "minimum": 0,
          "title": "Time",
          "type": "number"
        },
        "scale": {
          "default": 1,
          "maximum": 4,
          "minimum": 0.1,
          "title": "Scale",
          "type": "number"
        },
        "x": {
          "default": 0.5,
          "maximum": 1,
          "minimum": 0,
          "title": "X",
          "type": "number"
        },
        "y": {
          "default": 0.5,
          "maximum": 1,
          "minimum": 0,
          "title": "Y",
          "type": "number"
        },
        "rotation": {
          "default": 0,
          "maximum": 180,
          "minimum": -180,
          "title": "Rotation",
          "type": "number"
        },
        "easing": {
          "default": "linear",
          "enum": [
            "linear",
            "ease_in",
            "ease_out",
            "ease_in_out",
            "hold"
          ],
          "title": "Easing",
          "type": "string"
        },
        "ease_start": {
          "default": 0,
          "maximum": 1,
          "minimum": 0,
          "title": "Ease Start",
          "type": "number"
        },
        "ease_end": {
          "default": 1,
          "maximum": 1,
          "minimum": 0,
          "title": "Ease End",
          "type": "number"
        }
      },
      "required": [
        "time"
      ],
      "title": "ZoomKeyframe",
      "type": "object"
    }
  },
  "additionalProperties": false,
  "properties": {
    "schema_version": {
      "const": 1,
      "default": 1,
      "title": "Schema Version",
      "type": "integer"
    },
    "output": {
      "$ref": "#/$defs/OutputSettings"
    },
    "clips": {
      "items": {
        "$ref": "#/$defs/Clip"
      },
      "maxItems": 1000,
      "title": "Clips",
      "type": "array"
    },
    "text": {
      "items": {
        "$ref": "#/$defs/TextOverlay"
      },
      "maxItems": 200,
      "title": "Text",
      "type": "array"
    },
    "captions": {
      "$ref": "#/$defs/CaptionTrack"
    },
    "audio": {
      "items": {
        "$ref": "#/$defs/AudioTrack"
      },
      "maxItems": 8,
      "title": "Audio",
      "type": "array"
    },
    "assets": {
      "items": {
        "$ref": "#/$defs/AssetLayer"
      },
      "maxItems": 32,
      "title": "Assets",
      "type": "array"
    },
    "muted": {
      "default": false,
      "title": "Muted",
      "type": "boolean"
    }
  },
  "title": "Timeline",
  "type": "object"
}
```
