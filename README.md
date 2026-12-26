# CutAgent for Android

A native Kotlin/Jetpack Compose video editor, built from `CUTAGENT_KOTLIN_REPLICATION_GUIDE.md`. This repository originally contained only that specification.

For exporter integration, see the [native timeline JSON contract, audio/asset schemas and validated examples](docs/TIMELINE-FORMAT.md).

**CutAgent 0.51.0** adds team editing, project files and "Open with". The local APK is `dist/CutAgent-0.51.0.apk`; APKs are not stored in Git, so [build it](docs/BUILDING.md) after cloning. [AI graphics setup and editing guide](docs/AI-GRAPHICS.md)

### Open a video with CutAgent

Tap a video in Files, Drive, Telegram or another app and choose **CutAgent** under "Open with". CutAgent copies it into a new project and leaves the original unchanged.

### Edit as a team

Editors use CutAgent on their own Android phones with the creator's PC for AI graphics. Update the companion `hyper-frames-test` server first; its README has the PC and Tailscale setup.

**Join (editor, once)**

1. Install CutAgent and Tailscale. Sign in to Tailscale with your own account and accept the creator's share.
2. Open the invite link from the creator, tap **Open CutAgent**, then **Join**. The link works like a password, so do not forward it.
3. Add your own Groq key in Caption settings.

**Each video**

1. The creator sends the raw video. The editor opens it with CutAgent, adds captions, then taps **AI graphics → Send to PC & plan**.
2. The request waits. The creator opens **Team requests** on Home, checks it and taps **Start AI** or **Decline**. There is no notification, so the editor should message the creator.
3. The editor reviews the plan, adds photos, makes the video, finishes the edit and sends the MP4 back.

Plans, voice videos, visual checks and titles/descriptions each wait for the creator. Rendering a talking video does not. Editors see only their own jobs, and AI photo posts are for the creator only. The PC, its server and Tailscale must be running.

### Share a project file

On Home, tap **⋮ → Share project** to send an editable project with its media and custom fonts. The other person opens the file with CutAgent or uses **Open project file** on Home. They get their own copy; later changes do not sync between phones.

### Talking videos

**Daily Cricket News** turns a recorded roundup into numbered stories. In AI graphics, choose Daily Cricket News and optionally paste one update per line. Review the headlines and add photos where they help. [Watch a silent five-story graphics preview with fictional news](dist/Daily-Cricket-preview.mp4).

**Quiz** follows the recording. Use a sequence of hints for a mystery player, or ask individual questions and finish with a score check. Pause before giving each answer to leave time for a countdown. The progress bar follows the approved rounds.

**Auto** and **Creator + graphics** keep the original camera framing between graphics. The agent can place photos beside the presenter or inside an explanation. Dense timelines open with the Faster preview setting unless you selected a quality level. Export resolution stays unchanged.

Groq supplies the timed transcript. The editing agent checks the wording and cricket terms during the existing plan request. Provide name spellings in the script field. Ask for verbatim subtitles to skip rewriting.

### Faceless videos

All four looks can request real photos. Upload the requested shots during plan review. The agent can use a player portrait for an introduction, a dugout reaction for a turning point or a match photo beside a chart. It checks for missing photo references before rendering. If you skip an upload, the scene can use graphics alone.

Open **Home → Voice video**, add captions and choose a look. The agent uses clean cuts and holds photos and screenshots at a fixed crop. It chooses the emphasis from the narration. A screenshot can get a ring when a button is mentioned. A comparison can fill a bar or highlight a row while the labels stay still. A photo can hold without an effect. Automatic zooms, bounces, whip transitions and fades between scenes are off.

| Look | What changes on cue |
|---|---|
| Explainer | A diagram connects, or a detail on a screenshot gets a short callout. |
| Photo story | A name, line of context or turning point appears over a steady photo. |
| Trade card | A single figure or claim gets the accent while the player and team colours stay visible. |
| Stat story | A bar fills, dots light or a row is highlighted as the figure is spoken. |

Review photo requests and tap **Make the video**. The PC checks sampled frames and can revise a scene once. Import the new render to see the changes. Previously imported projects keep their original effects.

### Talking videos

**Daily Cricket News** turns a recorded roundup into numbered stories. In AI graphics, choose Daily Cricket News and optionally paste one update per line. Review the headlines and add photos where they help. [Watch a silent five-story graphics preview with fictional news](dist/Daily-Cricket-preview.mp4).

**Auto** reads the surrounding lines to choose a treatment for each thought. Small white player cards are reserved for playing XI entries and a single player’s compact stat. A story turn, serious opinion or breaking update can use a darkened lower frame and an editorial clipping. The photo, text and highlight remain separate layers. Auto can also leave the speaker on camera, cut to full photos or graphics, or put the speaker in a rounded window. Framing stays still through a reveal.

**Half-screen** puts the camera on the bottom in vertical projects unless you ask for “video on top”. Portrait price and headline scenes reserve space for a matching upload before fitting the type. Paper explanations can keep the subject visible as facts appear. The stage uses clean lettering without a drop shadow, and captions have a dark backing at the seam.

**Check visuals and fix issues** is optional for talking videos. **Creator + graphics** retains its own camera treatment. [Preview the eight graphic treatments](dist/Talking-looks-0.40.mp4)

**Video thumbnails** use the opening question and the sections of the finished edit to choose a cover. A team roundup can show up to three labelled photos. A single story can feature one player or a key figure. Open **AI graphics → Upload copy → Edit or save thumbnail** for the vertical and wide versions. [Open the guide](docs/AI-GRAPHICS.md).

**Photo editor in 0.48.0** automatically chooses a playing XI, squad, news, statement, quote, performance or ranking layout from your story. Add up to three photos. Tap to choose the lead or enable AI selection to send small previews to your PC and Claude. Update the companion PC server and restart it after active jobs finish.

**AI graphics in 0.36.0** adds two half-screen styles for talking videos. [Watch the four-second comparison](dist/CutAgent-Styles.mp4) or [see setup, timing and editing instructions](docs/AI-GRAPHICS.md). The companion PC server provides the layouts and must be restarted after updating it.

## Install on your phone

**Animation/photo library:** opacity/blur and mask-position keyframes, Back easing, timed flash/shake, photo frames/shadows, photo crossfades, word reveal/slam/count-up text, seven added sounds and blurred video fill are implemented in the existing lower controls. [Controls, native JSON and validation](docs/ANIMATION-LIBRARY.md).

**More offline fonts:** Text → Style now offers 22 choices in Essentials, Bold, Modern, Elegant, Handwritten and Telugu categories, including Anton, Archivo Black, Oswald, Outfit, Sora, Montserrat, Playfair Display and Noto Sans Telugu. Swipe the font row and use the sample to preview the selected face. **+ Add custom font · TTF / OTF** and **My fonts** remain available, including in saved caption styles. [Full font list, licenses and storage](docs/FONTS.md).

Clip joins offer 22 offline transitions, including Photo crossfade, in Classic, Camera, Reveal and Stylized packs. Toolbar Mirror and Mask work on main clips and overlays; overlay masks move with their layer. Text → Style → Add custom font imports TTF/OTF files into My fonts, including for saved captions. See the [feature comparison and roadmap](docs/EDITOR-PARITY.md) for remaining gaps and transition/font details.

**Filters, effects and track moves:** toolbar Filters/Effects offers 24 looks and 22 offline effects, plus direct Opacity controls. Hold and drag imported media between Video and Overlay, or use To overlay / To video; replacement moves preserve edit length and other layer timing. Styled/masked/mirrored photo previews now use the shared GPU shader. [Catalog, coverage, behavior and limits](docs/INSHOT-FILTERS-EFFECTS.md).

See [API-key setup and APK build commands](docs/BUILDING.md). Local builds and video style previews are in `dist`.

**Export screen:** an active export now opens a full-window modal above a blurred/dimmed editor, with a large centered progress ring, actual percentage when available, preparing/rendering/saving labels and Cancel export. Unknown progress remains indeterminate; 100% during saving stays onscreen until publication finishes. Back/outside taps do not dismiss it. Android 12+ uses the UI blur effect; Android 10/11 use one downscaled CPU-blurred snapshot (not a repeating screenshot loop). Preview remains paused during export. Closing/failed jobs remove the overlay; failures surface the underlying error. Handset blur/animation checks remain pending.

**Audio and caption downloads:** Export has quick download buttons; Captions → Downloads offers source/group and SRT/TXT choices. Audio saves as M4A without an API key. Caption download enables after generation and includes saved text edits and timings. Files save to Downloads/CutAgent. See [download behavior and formats](docs/DOWNLOADS.md).

**Cloud captions:** toolbar → Captions / Add → Generate English captions extracts selected speech audio locally and recognizes/translates it through Groq Large V3 (primary) or a configured hosted Whisper service, with optional Gemini backup; paid OpenAI is available only by explicit selection. Review results and insert one undoable group of editable Text cues. Caption presets start at the bottom center with a small bottom margin. Folded caption rows and active-cue texture reuse keep UI/rendering bounded. Home → gear opens encrypted personal provider settings. No speech model runs on the phone. Caption generation was confirmed working on the user’s phone. The optional server has not been deployed here. See [implementation and limits](docs/CAPTIONS-PLAN.md) and [Whisper server setup](server/whisper_api/README.md).

**Keyboard overlay:** the app root avoids system bars/cutouts without applying IME padding to the whole editor. Only the lower control overlay consumes keyboard insets. Video/header/playback bounds are independent of keyboard visibility, so the SurfaceView keeps its size and position; a compact input panel can float over part of the video above the keyboard. Home/search still avoid the keyboard. The multiline field scrolls internally, with Done/Close and automatic saving. Timeline zoom, folded groups and scroll state survive panel changes. Compose UI tests assert identical preview bounds before/during/after simulated IME insets while the field and caret remain usable. Actual OEM keyboard animation still needs handset verification.

**Text animation preview:** selecting a text Entrance/Exit preset now auditions that boundary using the live title draft. Preview entrance / Preview exit replay it after duration changes. The audition pauses after a short entrance hold or at the exit, and timeline scrubbing/Play cancel its bounded playback mode. Text animations occur only near the layer's start/end, so choosing Fade/Slide left at a middle playhead previously looked unchanged. Tests cover UI selection and persistent save of both presets, live overlay alpha/movement, saved export settings and short-layer preview ranges; they do not simulate hardware GPU frames.

**Export photo fix:** managed imports have extensionless filenames. The render plan now passes the stored MIME type for main-track media, overlays and audio, so Media3 selects `ImageAssetLoader` for photos rather than treating them as video tracks. This addresses the `Asset loader error` seen on a phone edit with photo overlays (`Unsupported track type: 4` in the export loader). Existing projects use their saved source metadata; no reimport is needed. Export failures now log the full exception and show the underlying cause plus Media3 error code. Regression checks exercise the actual configured Media3 factory for extensionless main photos/overlays, including person cutout, and generated backgrounds. Full GPU export still needs a phone retest.

**Offline guide and sounds:** Home → **Editor guide · features & buttons** opens 33 searchable, offline tutorials with button locations and steps. The canonical versioned JSON also exports into retrieval documents for future AI/RAG. **Add → Sound effects** adds 13 offline cues (including shutter, typing, boom, ding, swoosh-up, synthetic crowd cheer and bat crack), with preview and insertion at the playhead, normal audio controls and Undo/Redo/export support. The WAV pack totals 1,007,816 bytes. See [editor content and storage notes](docs/EDITOR-CONTENT.md) for the data format, storage/performance model and adding future presets. The starter pack itself uses no AI service. Optional cloud captions are described above.

The latest APK is `dist/CutAgent-0.51.0.apk`. Manually generated captions use at most five words per cue with bold Poppins and a quick editable pop entrance. Alternating words use customizable white/gold colors and larger even words; Word spotlight moves a padded crimson box behind the active word. Open Captions → Caption styles to change saved presets/colors across a caption group automatically. New captions default to reversible ALL CAPS. Text, overlays and audio share timeline tracks unless their timings overlap. Word timing is estimated locally from phrase timing. Existing saved captions stay unchanged. The instructions below describe the current app. Android **10 or newer** is required. Install it as an update using the same signing key to retain existing projects. These personal test builds use the local Android debug key.

**App logo:** the supplied root file is named `logo.png.png` (1920 × 1920, transparent). It remains unchanged. Density-specific `home_logo.png` resources remove empty margins and reduce bitmap memory. This tightly bounded artwork supplies a full-bleed adaptive/round launcher-icon background as well as the projects-screen badge. Android crops the launcher artwork to its icon mask, removing the previous black square/padding; some outer badge artwork is cropped to fill that shape.

**Bottom controls:** layer controls normally open in the lower editing area without a modal scrim. When the keyboard opens, a compact panel floats above it and may cover part of the fixed preview. With the keyboard hidden, drag a non-text-entry panel's top handle to change its height; Done/Close returns to the timeline. Text tabs are Text, Style, Layout, Effects, Timing and Position; image, audio, main-clip and generated-background controls use the same panel. Direct preview gestures remain available outside text entry/keyboard use.

**Layer-end menu:** tap the right edge of a photo/video/text/audio layer bar for **Clip end** and **Video end**. These trim/extend the end while preserving start/source-in, rather than moving the whole layer. Clip end uses the main-track clip containing the layer's start; Video end uses the whole edit. Audio/video options show a source limit when the remaining media is shorter. Still images and text can extend across the full edit.

**Text styling:** Style includes a hue/saturation color wheel, brightness and quick swatches; canvas and generated-background colors use the same picker. The categorized picker includes 22 choices, with bold headline, modern, elegant, handwritten and Telugu families, plus the original essentials. All 19 bundled families include licenses in `app/src/main/assets/fonts/`, sourced from the [Google Fonts repository](https://github.com/google/fonts). See [the font catalog](docs/FONTS.md) for all names and custom import. Layout adds left/center/right alignment and wrapping width. Text side grips reflow words without stretching letters: horizontal grips change column width, vertical grips request more/fewer lines by narrowing/widening it. Corner scaling remains uniform. Existing saved distortion is preserved until you reflow that title.

**Preview crash correction:** phone crash logs identified `UnsupportedOperationException: class android.view.TextureView` in `CompositionPlayer.handleSetVideoOutput`, triggered by `PlayerView.setPlayer` when an edit/video preview appeared. Media3 1.11.1 does not accept TextureView via that API. The retained preview now uses its supported SurfaceView, and readiness checks use `holder.surface.isValid`. The regression test now creates a real CompositionPlayer, attaches the actual preview layout, sets a composition, detaches and reattaches; the former resource-type-only test missed the API incompatibility.

**EGL safeguards:** explicit detach on disposal, surface-ready checks, one redraw in flight and coalesced pending updates remain in place. A first graphics-allocation failure releases the player and retries once with a 960-pixel draft and replay cache disabled; later failures remain visible. The original `0x3003` failure stack was no longer in the phone log buffer, so its exact trigger is unconfirmed. Host tests verify configuration/back-pressure, not whether that separate device-specific graphics failure is eliminated.

**Direct overlay/text editing:** tap a visible image, video overlay or text to select it. Drag inside to move; pinch to resize. The upper-left and lower corners resize both dimensions together, and the circular upper-right corner rotates. Edge-midpoint grips stretch images or reflow text as described above. Transforms keep the center fixed, save quietly after a completed gesture and remain undoable. Handles hide during playback and full screen. Double-tap text, or tap **Edit text**, to open the bottom text panel and keyboard. Text/font/color/bold changes preview live; valid edits save automatically. Image Position controls retain stretch/reset settings.

**Preview responsiveness:** position/size/stretch/rotation, clip grading/masks/motion and text edits update an immutable live snapshot without recreating the player. Playback decoders/audio remain prepared; structural, timing, audio, cutout and output changes still rebuild when needed. Text uniform scaling uses the cached glyph texture instead of rewrapping/rasterizing it every pointer move. Ordinary photos forming the top of the overlay stack use cached, bounded bitmap textures in preview, retaining crop/alpha/timing/z-order; video/cutout layers and photos below them remain native sequences. Only active photo spans decode/retain their pixels. Export retains native photo/video compositing and reads the same saved transform fields.

Single-video-input previews enable Media3's replayable cache and redraw the retained frame during paused edits instead of repeatedly decoding/seeking. Native multi-video/cutout stacks currently require coalesced seeks in scrubbing mode for paused updates, because Media3 1.11.1's MultipleInputVideoGraph does not implement redraw. These retain the player, but cannot promise the same interaction latency as cached still/text-only stacks. Device GPU/touch performance still needs handset verification.

In **Canvas → Preview detail**, choose **Faster** (960-pixel maximum edge), **Balanced** (1280, default), or **Sharper** (1920). This is an in-memory editor preference and changes GPU draft resolution only; it does not change source files, export resolution, fps or playback speed. The app already uses MediaCodec and GLES. Reusing prepared decoders and textures avoids unnecessary work; adding threads alone does not bypass decoder limits or per-frame person inference. Background removal and multiple simultaneous videos can remain expensive.

**Video opening and 60 fps:** version 0.10 fixes the preview configuration failure observed in the phone logs (`SingleInputVideoGraph ... cannot apply VideoCompositorSettings`) on a 1920 × 1080 SDR H.264 source. Main-track edits now retain Media3's default compositor settings; independent photo/video overlays use its multiple-input video graph and timed compositor. Text and music alone do not add video inputs. Errors show the underlying cause and Media3 code instead of suggesting a smaller SDR source for every failure.

In **Canvas → Frame rate**, choose 24, 25, 30, 50 or **60 fps**. The selection saves automatically and controls preview, timeline frame labels and export. For explicit canvas ratios choose **1080p**; **Default · first clip** follows the source's displayed dimensions, including 1920 × 1080 / 1080 × 1920. Existing projects keep their saved frame rate until you change it. Input video frames are capped at the selected output fps; choosing 60 does not synthesize new motion in 30 fps footage. Export retains the requested size/rate rather than silently reducing them. Actual decoding/encoding support and sustained 60 fps playback depend on the phone and enabled effects. HDR import remains unsupported. Preview defaults to a 1280-pixel long-edge draft (adjustable in Preview detail), while export uses the full selected canvas size.

**Background clips:** tap **Background** in the toolbar (or **Add background** in an empty preview). Choose Black, White, Slate, Cream or one of four gradients. A five-second background is appended to the main **Video** track and selected; existing footage and timed layers retain their positions. You can create a background without importing media. A new background-only edit defaults to **9:16** at 720 × 1280; existing edits and explicit canvas choices retain their size. Backgrounds fill the chosen canvas at any ratio.

Select a background and tap **Edit BG**, double-tap its timeline bar, or open its Background controls. Edit duration in seconds, choose a preset, choose custom colors with the color wheel, switch Solid/Gradient, change gradient direction or swap its colors. The ratio chips change the whole edit, as does Canvas. Changes save automatically. Timeline edges can shorten/extend the clip beyond its initial five seconds; split, copy, Earlier/Later and delete work as for other main clips. A single generated source span is bounded at 24 hours. Shortening the timeline clamps/removes layers outside its new end, consistent with other clip trims. Text and photo/video overlays render above backgrounds. Person cutout and source crop controls are excluded for generated colors.

For a title card after footage, add the video, tap Add → Background, choose Black, then **+ Add → Text** at the selected background's start. For a landscape video on a mobile canvas, start with a background, keep 9:16, then **+ Add → Overlay** and select the video. Move/resize that overlay and adjust the background/overlay durations as needed. Backgrounds are generated procedurally by the shared preview/export shader at canvas resolution; a bundled one-pixel PNG supplies Media3's still-image clock, so no generated full-size image files or external source references are needed.

1. Create a project, then tap **Clips** to import videos or photos to the main sequence. Imports are managed copies; originals are preserved.
2. Tap a clip in the filmstrip. Use its tall edge handles or the source in/out fields to trim it. Move the playhead inside the clip and tap **Split**. Earlier/Later reorders the selected clip.
3. Adjust speed, mute, volume, rotation, flips, In/Out animations, color or shape masks. Valid controls save automatically after a slider gesture or a brief pause in typing. Motion keys use clip-local time; creating a new key remains an explicit action, while selected key adjustments save automatically.
4. Tap **+ Add → Overlay** to add photos or videos, or choose Text/Audio. New layers default to five seconds, bounded by the edit/source length. Near the end, their start moves back to keep the full default duration. Video overlays have source-in, audio volume/mute, crop, split and stacking controls. Existing layers retain their saved timings.
5. In **Canvas**, choose **Default · first clip**, **9:16**, **16:9**, **2:3**, **3:2**, **4:5**, **5:4**, or **1:1**. Fit inside centers the footage without stretching. Background and canvas controls save automatically.
6. Select a clip, overlay or text layer, then **drag on the preview to move it or pinch inward/outward to shrink/enlarge it**. No settings panel needs to be open. **Size** opens Move & resize sliders and 25%, 50%, 100% video shortcuts. **Crop** opens an interactive source workspace: drag any of the four side grips or corners, or drag inside to move the crop selection. Choose Free/Original or a ratio below the source; presets lock that ratio during resizing. Expand **Manual edge percentages** for numbers. Reset restores the full source. Changes save automatically; Close returns to the composed editor preview.
7. Pinch the timeline or tap the magnifier to open the zoom slider and +/− buttons. Labels switch automatically from seconds to frames as the scale increases, using the output fps. Drag horizontally to scrub beneath the fixed center playhead. The ruler and all layer bars move together during scrubbing/playback. Zoom changes pixels per second, not playback speed.
8. Export saves an opaque H.264/AAC MP4 to **Movies/CutAgent**. Share from the completed export card.

Select a main clip or photo/video overlay and tap **Remove BG → Remove background** for automatic person cutout. Off preserves the edge settings; Remove people keeps the background with a person-shaped transparent hole. Edge strength and softness save automatically. A removed main background reveals the canvas color; an overlay reveals footage/layers underneath. The model targets people, not arbitrary objects, and may miss fine hair or held equipment. No background reconstruction/inpainting is performed.

Cutout uses the bundled [ML Kit Selfie Segmentation](https://developers.google.com/ml-kit/vision/selfie-segmentation/android) 16.0.0-beta6 model on-device. Media3 asynchronously supplies an upright decoded frame, resized to a maximum 512-pixel edge; stateless single-image inference produces raw soft confidence. Each future stays attached to its exact frame, without assuming constant source fps or applying a timeline offset. This prevents stale masks on seeks, trims, speed changes and VFR sources. Confidence is quantized to lossless 8-bit grayscale, then sampled bilinearly and thresholded/softened on the GPU. Source alpha is multiplied, never complemented; RGB and coverage undergo the same subsequent crop/flip/fit/motion transforms. Shape masks remain independent. This first implementation does not include recurrent temporal smoothing, correction brushes or selection of one person.

First playback may be slower while frames are analyzed; this is asynchronous frame processing, not a separate preparation job with progress. Off releases the cutout processor when the saved preview reloads, and export cancellation cancels the processing pipeline. Identical frame pixels/model configuration reuse a 12-entry in-memory confidence cache and a derived disk cache capped near 128 MiB (pruned every 32 writes). Cache identity includes pixel content, dimensions and a versioned model/mode/resolution namespace; the cache contains no original RGB frames. Eviction regenerates masks. Preview and export use the same effect and deterministic inference; numerical differences in decoded/scaled pixels can produce fresh inference. A model/inference failure stops the preview/export with a recoverable error instead of silently substituting original footage. Segmentation quality, mask stability and performance still require device tests.

Drag the left or right grip to preview the first or last retained frame. Extending beyond the current video cut temporarily previews that source on its own, with the full composition returning on release. The ruler shows the source boundary and duration, and a drag creates one undo step.

Tap a clip in the filmstrip to select it. Split and Delete sit together at the bottom. Tap a join to choose a transition, or drag a selected edge to trim and restore source footage. Hold near the edge to keep scrolling. Deleting a clip keeps the same source frame under the playhead where possible and takes you to the join if that frame was removed. Independent layers retain their project times and are clipped at the new end. Tap a track label to fold it or use the magnifier for zoom and Fold all. Tap the time readout to show the seek bar.

Editor resolution labels and gesture hints do not cover the video. A selected overlay/text shows manipulation grips while paused; playback/full screen hides them. Below the project header, space is divided **50/50 between preview and editing controls** on normal screens. On short screens the preview shrinks to keep the timeline accessible. Video is fitted into that area without stretching or additional crop, so wide videos retain margins. Size, Crop and Remove BG share the horizontally scrollable toolbar below the timeline. Use the **full-screen icon beside the transport** for immersive playback, with fit-to-screen video and controls in a separate strip. Exit with the full-screen-exit button or Android Back. Rotation follows the device. Full-screen uses the current draft detail setting.

The crop workspace shows the uncropped source at the selected clip's source time, with output effects/placement excluded so all source edges remain accessible. Source audio is muted and the frame stays paused. The normal compositor is suspended while this source viewer is open. When you adjust a clip crop, the selected source rectangle fits inside the canvas, overriding Fill for that clip so it cannot remove extra edges. An earlier zoom above 100% is reduced to 100%; a smaller size is retained. Position is constrained only as needed to keep the selection visible, including static rotation. Canvas dimensions, timing, grades and motion keys stay intact. Explicit masks, motion animations and subsequent manual zoom can still hide content intentionally. Preview and export use the same saved framing. Old projects retain their prior framing until you adjust Crop again; drag an edge or use Reset to adopt the correction. Entering/leaving Crop clears temporary preview adjustments.

Inspector edits save after 400 ms of inactivity, with slider saves deferred until release. Closing a panel, changing selection, going home/background, Undo/Redo or exporting flushes the pending valid edit. Invalid/incomplete text stays local with an inline hint and retains the last saved values. Color, mask and size can preview through live shader uniforms without rebuilding the composition for every slider movement. Changes that alter media timing, text/image textures or audio rebuild the preview after settling. Hardware performance still needs phone testing.

Photo/video overlays preserve source alpha and have independent timing, position, width, opacity, rotation, crop and Forward/Backward stacking. Native Media3 sequences use transparent time gaps and full-canvas straight-alpha effects, with the main sequence underneath and titles above. Overlay video audio participates in the mix and respects master mute. A maximum of three simultaneous video overlays and eight simultaneous overlay/text layers is enforced; sequential video overlays can exceed three. Photo decoding in preview/export has a 1448-pixel maximum edge, keeping RGBA bitmaps below 8 MiB; large photos may be downsampled. Native sequence/prebuffer textures can exist outside an active layer's span. Sources remain referenced throughout Undo/Redo history.

For a square video inside a portrait canvas: choose **9:16** with **Fit inside**, select the clip, pinch inward on the preview (or choose **Move & resize → 50%**), then drag it to its position. The square stays square and the canvas stays 9:16. These gestures change the selected media, independently of timeline zoom. Clip size is relative to its fitted size; image width is relative to canvas width. Centers stay inside the canvas. Text gesture previews scale the cached title while dragging; after saving, the title is redrawn at its final font size, so line wrapping may change.

Default follows the current first clip's display-oriented dimensions, including 90°/270° video rotation metadata. It is independent of that clip's crop/size and follows a new first clip after reordering. Odd dimensions gain at most one pixel for MP4 alignment. Explicit ratios stay fixed when clips change; their short edge is 720 or 1080 pixels. Preview renders a draft with a selectable maximum edge (1280 pixels by default); export retains the full requested canvas dimensions. A device encoder can reject an original size it cannot encode, in which case choose an explicit smaller canvas.

## Implemented in this build

- Offline projects, rename/search/archive/restore/delete, Room transactions, monotonically increasing revisions and persistent branching Undo/Redo.
- Managed imports with stream probing, source identity, HDR rejection, storage checks and original-file preservation.
- A continuous microsecond timeline; trim, split, duplicate, reorder and delete; automatically saved video/image/title/audio controls; collapsible groups and layer tabs; independent movement/trim; continuous zoom with adaptive second/frame labels and precise snapping. Visible-range drawing and a fixed playhead keep the ruler and layers scrolling together without allocating a timeline-sized view.
- Video and photo sequences, 0.25–4× speed (pitch follows speed), per-clip/master mute and gain, seven canvas ratios plus original-first-clip sizing, background color, contain/cover, independent clip size/position and non-destructive source crop.
- Main-track five-second solid/gradient background clips, including black/white and gradient presets, custom colors/direction, editable duration, default 9:16 for an empty edit, canvas ratio changes, trim/split/copy/reorder and text/video overlays above them.
- Shared CompositionPlayer/Transformer plans; GLES grading, brightness/contrast/saturation/gamma/vignette, reflections, flips and rotation.
- Circle/rectangle/rounded rectangle/linear masks, finite feathering and inversion, in output-canvas coordinates. Masked regions reveal the canvas color (black by default).
- 10–400% scale/pan/rotation keys, linear/ease-in/ease-out/smoothstep/hold, and preservation of sampled easing intervals during trim/split.
- Independent fade/slide/zoom/pop/bounce/spin In/Out animations. Cached Android text textures with independent timing, position, color, size, bold and animations. Up to eight overlay/text layers may overlap, with an 8 MiB limit per decoded photo or rendered title.
- Independent alpha photo/video overlays with timing, source-in, audio, size, position, opacity, rotation, crop and stacking, composited below titles. Five-second insertion defaults for text, overlays and music. On-device person background removal for main clips and overlays, with cached per-frame confidence and editable edges.
- Independent music tracks with timing/source-in, gain/mute and sample-counted fades. Gaps synthesize silence; track audio participates in both preview and export.
- Foreground export notification/cancel, immutable revision snapshots, staging, pending MediaStore publication, failed-job history and interrupted-job reconciliation.
- Source garbage collection preserves references in every project's Undo/Redo history, including archived projects.

## Scope and verification limits

This is **the first core-editor build, not completion of every feature in the guide**. These are still outstanding:

- Two-video overlap transitions and their audio policy. Photo-only crossfades are now available.
- Direct rotation handles for main-track clips. Overlays and titles already have a rotation grip; main clips support drag/pinch and rotation sliders. Source cropping has interactive handles in its dedicated workspace.
- Separate persistent matte-preparation jobs, temporal smoothing, model selection, object cutout, selected-person tracking and correction brushes.
- Reverse/boomerang/freeze, speed ramps, sharpening, word-accurate speech alignment, EQ/ducking and looping music.
- Proxy generation, thumbnail/waveform caches, measured adaptive preview tiers and thermal tuning.
- Full legacy web timeline JSON interchange. Native documents have the separate `cutagent-native` marker and version 15; they do not claim to implement Appendix A. Native v1–v14 projects/history upgrade with saved framing, canvas and layer timings retained. Wrapping defaults to automatic, alignment to center and font to system. Existing scale/rotation/stretch values remain intact. Text decoration and word styling default to neutral; saved caption groups retain their wording, timing and animations. The serialized `images` array is retained for compatibility and stores photo/video overlays. A main clip's optional `background` holds its generated style/colors/direction; those clips have no imported source ID. Unknown native fields/versions are rejected.

Validation covers compilation, unit/lint checks and package/signature verification. The latest changes still need handset UI/playback/export testing. These checks cannot establish decoded-frame parity, sustained playback, segmentation quality or hardware encoder behavior. The preview compositor is capped, but decoding still uses original sources rather than proxies; long-GOP/4K sources can make seeking slow. No frame-rate or smoothness guarantee is made before handset measurements. Unsupported HDR imports are rejected rather than silently treated as SDR. Deleting a project cannot delete the user's external original.

## Build in Android Studio

Open this folder, let Gradle sync, choose the `app` configuration and build/run. Pinned toolchain: AGP 9.3.2, Gradle 9.5.0, Kotlin 2.2.10, Compose BOM 2026.02.01, Media3 1.11.1, Room 2.7.2, compile/target SDK 37. The local `local.properties` points to the installed SDK and is not portable.

On this Windows machine:

```powershell
.\build-android.ps1
```

The script uses Android Studio's JBR, a short local socket directory to avoid the Windows Java Unix-domain socket path error, and builds one optimized release APK by default, runs `testDebugUnitTest`, and checks `lintDebug`/`lintRelease`. It copies the optimized APK into `dist` only after successful verification. Gradle initially needs internet access to obtain dependencies. Core editing and the guide remain offline. Optional cloud captions request internet access and need a configured provider key or hosted service. Normal editing/rendering does not call a caption provider. APK packaging remains on hold; source checks use `./build-android.ps1 -Tasks testDebugUnitTest,lintDebug,lintRelease`.

The host tests include Robolectric/Media3 regression checks for the exact single-input compositor call that failed on the phone, single-video projects with text/music, multiple-input photo/video overlays and timed transparency, generated backgrounds, 1080p/60 fps render plans, and actionable preview errors. These do not emulate hardware video decoding, GPU rendering or the encoder; the phone pass below checks those.

## Phone acceptance pass

1. Import 5.8s and 10s clips; the timeline should total 15.8s. Listen across the join.
2. Split a 2× clip, undo/redo, relaunch and reopen. Check source ranges and original files.
3. Set a 50% scale key and a 100% key two seconds later. Confirm a 75% midpoint and continued playback after the last key. Trim across an eased key interval.
4. Test all mask shapes in portrait, landscape and square, feather 0/0.25, inverse masks, reflections and rotations.
5. Add overlapping titles and timed music. Export and verify text appearance, audio fades, duration and sound on a separate player.
6. Rotate/background/return, scrub rapidly, cancel export, export again, and reopen after Android stops the process. Failed jobs should remain actionable.
7. Record phone model, Android version, source codec/dimensions/fps, output size, elapsed export time and any error text. Performance claims await this pass.
8. Fit a landscape clip inside 9:16: it should be centered with background above/below. Move it upward, resize, crop, Undo/Redo, reopen and export. The canvas ratio should stay fixed and the output should preserve the saved placement/crop.
9. Test every ratio, original rotated portrait footage, and original sizing after reordering the first clip. Verify actual MP4 dimensions in a separate player.
10. Zoom continuously from seconds to individual frames using the slider and pinch. Video/audio speed and duration should stay unchanged; timeline movement should increase with zoom. The center playhead must stay fixed while the ruler and all open/folded timed bars move together. Measure smoothness on the device.
11. Add text, a transparent image and music. Each should appear as an independent five-second layer (or the available duration for shorter edits/sources). Fold/reopen groups and rows; playback/export must retain their content. Move and trim each selected layer without affecting the others, then Undo/Redo and reopen.
12. Change color/mask/size with sliders; type title text, timing and hex colors; close a panel immediately, Undo/Redo, switch layers and export. Verify each valid edit survives without an Apply button, one slider gesture creates one undoable edit, invalid partial fields retain saved values, and typing focus remains stable after saving.
13. Put a square clip inside 9:16, shrink it to 50%, then move it toward a corner without opening settings. Repeat for an image and title. Crop from the visible Crop button, close/reopen the panel, Undo/Redo and export. Verify aspect, placement, crop and canvas dimensions in a separate player.
14. Open Crop on rotated video and an image overlay. Drag all four edges and corners, move the selection, lock each preset ratio, edit manual percentages and Reset. Reopen and export. Verify no crop handles cross or leave the source, and cropping retains canvas, clip timing and placement. Enter/exit full screen while paused/playing, rotate, scrub, background/return, and confirm no editor labels obscure the video.
15. Reopen a video that previously showed “try a smaller SDR source.” Test 1080p SDR H.264 at 30 and 60 fps, select Canvas → 60 fps, seek and play across joins, add a photo/video overlay plus text/music, then export. Verify the MP4's actual size and frame rate and watch it in another player. Check the 50/50 layout leaves the transport, toolbar and timeline usable. Record codec errors and frame drops separately from configuration errors; also test HEVC SDR where the phone supports it.
16. Tap overlapping photo/video/text layers in the preview. Drag each scale grip, all four stretch grips, the rotation grip and the content; verify handle alignment after rotation/crop and one Undo per gesture. Resize text without reflowing its wording. Double-tap text / use Edit text, type continuously, change color/bold, close immediately and reopen. Verify quiet saving, uninterrupted input, Undo/Redo and export/reopen parity. Try transparent PNGs, rotated-EXIF photos, mixed photo/video stack orders and photo cutout. Compare Faster/Balanced/Sharper playback and paused manipulation with/without person cutout, preserving export settings. These tests measure performance on the actual device.

## Engine references

The adapter is pinned against the official [Media3 release notes](https://developer.android.com/jetpack/androidx/releases/media3), [CompositionPlayer documentation](https://developer.android.com/media/media3/transformer/compositionplayer) and [Transformer composition guide](https://developer.android.com/media/media3/transformer/composition). Experimental player calls are contained in `EditorViewModel`; shared plan construction and GPU code live under `engine/`.
