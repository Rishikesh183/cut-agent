# SA vs AUS layered-preview stall (2026-10-28)

Reproduced on the connected Samsung SM-A156E in `sa vs aus · AI 9:16 · 09:15`,
saved revision 3. The transport advances and audio runs, but the displayed frame
can remain from an earlier scene. After a seek to zero, a later photo also remained
visible as the transport advanced through 0, 1.9, 4.0 and 5.6 seconds.

The saved project has 20 main clips, 13 image/video overlays, 20 titles and two
continuous audio layers. Preview packs the native overlays into two video lanes,
plus the main video lane. One overlay uses live person segmentation at 22.8–28s;
that can add processing cost, but the freeze was reproduced before this section.

The captured Media3 logs show different underlying playback positions when paused:
overlay sequences 0/1 and audio sequences 3/4 were at 3.97s, while main sequence 2
was at 12.41s. This is evidence of a stalled layered playback pipeline, not proof
that the imported source file is corrupt. The exact low-level blocking edge has
not yet been isolated.

## Source change

`PreviewPipeline.create` now enables Media3 1.11.1 per-stream media progression
for multi-video-input previews. This lets individual audio/video renderers advance
across period boundaries independently. The previous configuration used Media3's
default `false`; this edit mixes blank intervals, still images and video periods
with continuous audio. Single-input previews retain the previous configuration.
Export construction and saved projects are unchanged.

This is a targeted candidate fix, not a confirmed handset fix. The user needed
to disconnect the phone before installation/retesting. The app was stopped and
no update was installed. Do not claim smooth playback has been verified.

Host validation: the debug APK built, and all 11 tests in `PreviewPipelineTest`
and `ExportPipelineTest` passed. The broad unit-suite run was stopped while an
unrelated Compose `VideoToolsTest` waited for Compose roots; it is not a passing
full-suite result. These host tests check pipeline configuration and asset routing,
not hardware playback or the effectiveness of the candidate synchronization change.
Debug and release lint also completed successfully with no errors.

## Retest when the phone is available

1. Install the candidate debug APK as an update without uninstalling.
2. Open the same saved edit, seek to zero and play. Confirm that the opening text
   animates and the graphic appears at 4s while the voice stays synchronized.
3. Check the photo cards at 12.2–17s, live person cutout at 22.8–28s, and later
   photo scenes. Seek back to zero after a photo scene and confirm the opening
   video replaces it promptly.
4. If still blocked, capture per-sequence position/readiness and compositor frame
   timestamps. Isolate native overlay lanes and main-track audio on a diagnostic
   copy, preserving the original edit. Consider a cached preview render only
   after confirming which stream is blocking.

Local project snapshots, original installed APK and captured logs/screenshots are
in `.build-tmp/render-investigation/` for this investigation. They contain personal
media and are not delivery artifacts.
