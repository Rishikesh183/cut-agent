# CutAgent (Android video editor)

Kotlin + Jetpack Compose + Media3 1.11 (CompositionPlayer preview, Transformer export) editor used by the CRICMAWA
cricket creator on a Galaxy A15 (MT6835, 90 Hz). The AI graphics server lives in `../hyper-frames-test`
(its CLAUDE.md); it builds projects this app imports, and its validator compiles this app's model code.

## Layout (`app/src/main/java/com/cutagent/editor`)
- `model/`: project schema (`Timeline.kt`: Project, Clip, ImageLayer, Title, ...), pure edit logic, validators. Keep
  logic here and unit-test it.
- `engine/`: `RenderPlan` (project -> Media3 Composition, preview and export), `EditorShader` (one GL program for
  clips and layers), `TimedPhoto` / `PhotoBake` (still overlays baked once), `CutoutStill`, `PersonCutoutEffect`,
  `ExportService`, `Mp3Export` (jump3r LAME, Android has no MP3 encoder), `PreviewPipeline`.
- `ui/`: Compose screens (`Editor.kt` toolbar, `TimelinePanel`, inspectors, `MotionScreen` = AI graphics).
- `motion/`: client for the PC server. `TeamInvite` (editor links), `MotionBundle.export/import` (Share project files,
  same format as the server bundles). `MotionConfig.member` is empty on the creator's phone, else the editor's name.

## Build and check
- `.\gradlew.bat :app:testDebugUnitTest --tests "com.cutagent.editor.model.*" --tests "com.cutagent.editor.engine.*" :app:assembleDebug -q`
- Bump `versionCode`/`versionName` in `app/build.gradle.kts` for every APK you hand over.
- Install: `adb push` the APK to /data/local/tmp then `adb shell pm install -r` (wireless adb drops on streamed installs).
- Fonts: catalog in `model/TextStyle.kt` must match `assets/fonts/google-pack.json` (hashes, categories) or
  `BundledFontsTest` fails. New font ids also need the server validator rebuilt.

## Preview performance (measured on the A15; do not regress)
- One video stream only: a second video sequence makes Media3's compositor freeze at clip joins (sound runs on over a
  stuck picture). Stills become overlays (`RenderTracks.liftable`); silent moving cut-outs show as a still in preview.
- All plain main-track clips share ONE `EditorEffect.timeline` instance: Media3 rebuilds the whole GL chain (and every
  overlay bitmap) when consecutive items' effect lists differ.
- Overlay passes hold at most 15 overlays; still layers share lanes.
- While playing, the UI clock runs at 25 Hz (`PLAYING_CLOCK_MS`), not per display frame.
- Measure with a screen recording and compare against the source render (HyperFrames scenes hold still by design);
  check the battery first (low battery throttles). Remaining cost: decoder switch at clip joins.

## Working rules
- Small focused changes, unit tests for model/engine logic, run the tests before handing over an APK.
- Never drive the phone UI while the creator is using it. Never re-test a project they already finished.
