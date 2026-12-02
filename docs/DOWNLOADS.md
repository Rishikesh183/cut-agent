# Audio and caption downloads

Open **Export → Download audio / Download captions** for quick saving, or
**Captions → Downloads** for source, caption group and format controls.
Files appear in **Downloads/CutAgent** and can be shared from the app.

Audio is M4A/AAC from the selected speech source: the main speech track, one main
clip, a video overlay or an audio layer. Main speech excludes muted main clips,
added music and sound effects. Select an audio layer explicitly to download it.
The download preserves trims and playback speed. Silence before, between and
after selected source segments keeps the file aligned with project timestamps.
This is selected-source audio, rather than a mix of every audible layer.
Audio download works without generating captions or configuring a provider key.

Caption download stays disabled until generated captions exist, either in the
current recognition review or saved in the edit. Ordinary manual text does not
enable it. A review uses its recognized words; saved captions use current text
edits, capitalization and timeline timings. Choose all saved captions or one
generated group. Saved groups remain downloadable after reopening the project.

- **SRT** contains numbered UTF-8 subtitles with project timestamps. It preserves
  gaps and supports Unicode, multiline text and edits longer than an hour.
- **TXT** contains caption text without timestamps.

SRT/TXT do not encode fonts, alternating colors, word spotlight or animations.
Export MP4 to retain those visual styles. Neither download calls a cloud API.

## Implementation and validation

`CaptionFiles` derives downloadable sets from review/group IDs and serializes
them without credentials or project internals. `AudioRenderPlan` builds an
audio-only Media3 composition, with source MIME types, trimming, speed and
explicit timeline silence. The existing foreground export service handles codec
work, progress, cancellation and the completed job/share entry. Audio export
pauses the video preview while working.

`DownloadStore` uses Android 10+ MediaStore Downloads, requires no broad storage
permission and publishes a pending row only after a successful complete write.
Failures and cancellation remove partial rows/files. Audio uses the existing
temporary export/cache lifecycle. No project schema or database migration is
needed.

Unit/UI tests cover caption eligibility, saved edits and groups, SRT timing and
encoding, selected audio sources/trim/speed/silence, pending publication and
cleanup, disabled/enabled controls and audio progress labels. Actual hardware
AAC encoding and the handset Files/share apps still require a device check.
