# Clip transitions and live controls

Version 0.15 adds a + button at each adjacent main-clip boundary in the expanded
Video track. It follows timeline scrubbing and zooming and opens lower controls
for None, Fade through black, Flash white or Zoom fade, duration and preview.

These are visual boundary transitions: half runs on the outgoing clip and half
on the incoming clip, without overlapping or retiming clips. Total duration is
limited to the shorter adjacent clip, and each half is at most half that clip.
Edit duration, captions, overlays and original audio stay at their saved times.
The shader blends the main image/canvas to black or white; Zoom fade also scales
the clip by up to 22% near the join. It adds no decoder, GPU texture or media stream.

Native schema 11 adds `Clip.transition`: `{rightId, preset, durationUs}`. Older
v1–v10 projects/history receive neutral None values. Links identify both adjacent
clips. Splitting transfers an outgoing link to the last split part; deleting,
reordering or duplicating clips prunes invalid links without retargeting them.
The existing project JSON, validation and Undo/Redo paths preserve these values.
Preview and export share the same transition math and shader. Clip effects use
local time relative to clip placement, including clips after the first one.

Toolbar → Animations now owns clip entrance/exit controls and their bounded
auditions. Clip settings omit duplicate Canvas/Crop tabs; dedicated framing tools
remain in the main toolbar. Canvas has its own panel. Text effects remain available.

Paused preview redraws coalesce at 16 ms with the replayable cache. Some devices
omit frame metadata callbacks for redrawn frames, so a 100 ms watchdog completes
the pending gate and replays the latest dirty state. Initial rendered frames also
request the latest draft. A redraw does not interrupt play-when-ready buffering.
Clip settings copy only rotation/flip fields they own; Color copies only grading
fields, preserving changes from another inspector while saves finish.
The editor requests frame-clock updates only during playback. Transport position
follows playhead changes directly instead of running a second continuous polling
loop while paused. The full-editor UI regression test exercises join selection
from another selected clip and verifies the picker remains open.

Host tests exercise transition persistence/removal, split/pruning, duration bounds,
boundary symmetry/zoom, clip-local clocks, preview reuse, plus-button navigation,
live Color/Mask settings and the separated Animations panel. Hardware GPU playback
and exports remain handset acceptance checks.

## Renderer lifetime and recovery (0.16)

Media3 1.11.1 DefaultVideoFrameProcessor.configureEffects releases intermediate
shader programs when the next input has a different effect list. OverlayShaderProgram
releases its overlays, while the composition retains and reuses those Effect objects.
Previously TimedTitle retained an old raster key after recycling its bitmap, and all
four custom bitmap overlays retained a recycled lazy transparent bitmap. Caption
batches also retained the active ID after releasing their child renderer. A clip
with a new animation could therefore return null or recycled pixels at the cut.

Overlay placeholders now allocate again after release. Text raster keys and caption
selection reset with their pixels; release is repeatable. Caption settings no longer
change renderers or recycle pixels between texture upload and texture-size lookup.
Photo settings use the uploaded crop dimensions rather than recropping during that
lookup. Caches remain bounded; old rasters/decoded photos are still freed.

The player automatically rebuilds once per project session for frame-processing or
EGL allocation errors. Position and playWhenReady survive the rebuild, including
buffering. The existing EGL fallback disables replay cache and reduces preview size.
A first frame does not reset the retry budget, preventing repeated crashes at a
later cut from restarting playback forever. Play explicitly rearms recovery and
recreates failed or absent players. Failed players cannot enter the preview-reuse
shortcut. Effect edits that require a rebuild also preserve playWhenReady instead
of relying on isPlaying, which is false while buffering.

OverlayLifecycleTest executes Media3 BitmapOverlay.getTextureId/getTextureSize across
repeated release/reactivation, caption switches and backwards seeks. Only GL upload
IO is shadowed; native bitmap access rejects recycled pixels. Handset decoder/GPU
behavior still requires a phone test of the reported split and animated second clip.
