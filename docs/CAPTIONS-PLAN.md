# Cloud captions

Cloud captions shipped in 0.12; the user confirmed generation works on their phone.
Version 0.14 adds two customizable word styles with bold Poppins and pop entrances. No speech weights
run on the phone. The optional hosted Whisper server has not been deployed here.

## Workflow

Home → gear → Caption settings, or Captions → Caption settings, stores personal
credentials separately from projects. Toolbar → Captions (also Layer → Generate
English captions) selects main-track speech, one clip, a video overlay or imported
narration. Generate uploads only that source's audio. Review short caption text/timing,
remove unwanted cues, choose a style and insert one undoable Text batch. Existing
manual text is retained. A folded Captions row exposes individual cues when expanded.
Edit wording/timing through the normal Text controls after insertion.

New caption presets start at the bottom center, with a 4% canvas-height margin below the rendered text box (including wrapping and style padding). The featured presets are Alternating words and Word
spotlight. White on black, White outline and Yellow highlight remain available.
Font, color, background opacity/padding, outline color/width,
wrapping, alignment and position remain editable. Apply style & position to this
caption group copies visual fields across its cues without changing words/timing.

After source-speed/time mapping, provider phrases split locally into balanced
groups of at most five words. All words/punctuation and the original phrase's
start/end are preserved, along with silence between phrases. Internal boundaries
use relative word lengths, so these are estimated timings, not word alignment.
Old cached phrase results use the same splitting without another API call.
Existing saved captions stay unchanged; the new defaults apply when generating
and inserting captions.

New captions use bundled bold Poppins and a pop entrance lasting at most 180 ms
(approximately one quarter of a short cue). Text → Effects can change the entrance or select None;
Apply animations to this caption group copies entrance/exit settings across cues.
Existing saved typing effects remain available and unchanged until the user chooses
a new preset. No additional AI work is used for animation.

## Word-style implementation

`CaptionWordStyle` is saved on each normal Title as `wordStyle`:

```json
{"pattern":"alternating","secondaryColor":"#FFD34E","emphasisScale":1.14,
 "highlightColor":"#C52D48","padding":6,"cornerRadius":6}
```

`Title.color` is the primary color, white by default. Alternating words restart
at color 1 on each cue: odd words use that color, even words use color 2 and a
14% larger size. Color changes leave the alternating pattern intact. Word spotlight
keeps every glyph in the primary color and draws one crimson rounded padded box
behind the current word. It advances by word-length-weighted estimates within the
cue; this is not forced alignment to Telugu speech or reordered English translation.
Changing cue Start/End retimes its word sequence. Seeking backwards is deterministic.

The review panel offers presets, a sample and expandable color controls before
insertion. Selected text → Style exposes the same controls and font/size settings.
Apply style & position to this caption group copies word styling without modifying
wording or timing. Choosing a preset and applying it to the group also copies its
pop entrance, so existing typing captions can be restyled without regeneration.
Colors use one expandable wheel at a time, with labeled swatches. Spotlight padding
and rounding, and the alternating size difference, are editable.

Rendering uses shaped word ranges in StaticLayout (including wrapping), with
separate highlight rectangles per line. Relative size/color spans share the same
layout used by selection bounds. The active-word index enters the raster cache key;
there is no extra media sequence or texture per word. Between word changes the
bitmap is reused. Live recoloring, preview and export use the same renderer.

## Routing

Auto selects the first fully configured service:

1. Groq: Groq API key, using `whisper-large-v3`.
2. Hosted Whisper: full HTTPS translation endpoint AND server access token.
3. Gemini: Gemini API key.

Paid OpenAI requires explicit selection and its own key; Auto never selects it.
Groq uses `https://api.groq.com/openai/v1/audio/translations` with `verbose_json`
phrase timestamps. Turbo is not used because it does not support translation.
Published free-plan rate/audio quotas apply; exact account limits can differ.
Groq calls are spaced at least 3.1 seconds apart within a job for the published
20 RPM limit. After primary failure, remaining uncached chunks use configured
Gemini backup without repeatedly calling the failed primary.

An explicit preferred service must be configured. Blank credentials never trigger
a call. Failed Whisper requests can use enabled/configured Gemini backup. Failure
of a hosted service does not silently switch to paid OpenAI. Cancellation never
invokes backup. Generation changes no project data until review insertion.

Explicit OpenAI uses `/v1/audio/translations`, `whisper-1`, an extension-bearing WAV filename,
`audio/wav` MIME type and `response_format=verbose_json`, returning English phrase
segments. Hosted Whisper uses the same contract. The authenticated FastAPI/
faster-whisper service is documented in [server setup](../server/whisper_api/README.md).

Gemini uses `generateContent`, inline WAV and a constrained JSON segment schema.
Its initial configurable model is `gemini-3.1-flash-lite`. The prompt requests short
English translations of audible speech and no invented captions for silence/music.
Incomplete/untimed results are rejected. Times are model-estimated phrase boundaries,
not forced-aligned English words. Account/model quotas apply; a Gemini key is
necessary, and a billing-enabled key can incur charges.

OpenAI Whisper costs $0.006/audio minute as checked on 18 October 2026. The panel
estimates source minutes including context; retries/regeneration add usage. It does
not read or claim to know the user's remaining credit balance.

## Local audio and time mapping

`CaptionAudio.kt` uses MediaExtractor/MediaCodec for audio only. It decodes at most
62 seconds at once, downmixes to mono, resamples to 16 kHz PCM16 WAV and retains
missing-packet gaps as silence. It creates no video frames, full-edit audio buffer
or extracted audio files. Recognition runs on original-speed source audio, avoiding
another pitch/time-stretch pass.

Main-track selection skips backgrounds, clips without audio and muted/zero-volume
clips. Added music and SFX are excluded. Explicit overlay/narration selection can
recognize that source even if muted for playback. Master mute does not prevent
recognition of explicitly selected speech.

Chunks have 60-second core ranges plus up to one second of neighboring context.
Each returned cue belongs to the core containing its midpoint; clamp to the core,
offset to source time, then map with:

`timelineStartUs + (sourceUs - clip.inUs) / clip.speed`

This preserves trim, placement, speed and pauses between separate sources. Source/
chunk joins can still need manual word/timing correction. Telugu/English reorder
words; phrase timestamps do not establish accurate per-word English alignment.

Recognition/translation uses learned models remotely. Extraction, resampling,
mapping, parsing, caching, styling and rendering are conventional local code.
This feature adds no local speech model or translation SDK/model download.

## Storage

Native project schema is **12**; v1–v9 projects/history upgrade with neutral
`wordStyle.pattern="none"`. Old text colors, fonts, animations and timing remain
unchanged. Version 10 word styles remain intact; older main clips gain a neutral None transition. Future unknown schemas remain rejected. Title
includes `decoration`, `captionGroupId`, `wordStyle` and `capitalize` (false when absent). Decoration holds background color/opacity/
padding/rounding and outline color/width. Preview, export and selection bounds use
the same TitleRaster. Captions use normal project JSON/Room and persistent Undo/Redo.

Credentials are AES-GCM encrypted using Android Keystore and stored in
`noBackupFilesDir/caption-credentials.bin`. They never enter project/history/export
JSON, guide/RAG data or APK resources. The settings window masks keys, prevents
screenshots and excludes them from Activity saved-state bundles. This is a personal
bring-your-own-key flow. Public distribution with app-owned keys needs a server-side
credential boundary.

A disposable 8 MiB app-private cache stores versioned JSON with provider/model,
audio hash, language, phrase timing and original recognition cues. Hosted URL
identity is hashed; no audio/video is cached. Successful backup results are checked
before retrying failed primaries. Moving/styling/editing saved captions makes no
network calls. Android can evict cache data without affecting saved project text.

Clear cached recognition results in Caption settings for fresh recognition or
after changing the model behind the same hosted URL. Each successful chunk is
cached before the next, so a rerun can reuse cancelled-job progress. The in-flight
job/review is not persisted across process death. Keep the app visible during
generation; unlike MP4 export, caption jobs currently have no foreground service.

## Rendering and limits

Contiguous nonoverlapping cues share one BitmapOverlay, retaining only the active
caption raster. Overlapping manual edits split into batches preserving original
z-order. Timing/group changes rebuild batching; visual changes update live overlays.
Typing rerasterizes only when the visible character changes; finished frames reuse
the bitmap. Only the current bitmap is retained, not a bitmap for every letter.
Preview and export share this path; ordinary manual text keeps its saved animation.
The existing eight-simultaneous-image/text-layer limit still applies.

The **200 total text item** cap remains. Review blocks insertion beyond available
capacity; remove cues or choose a shorter clip. Manual text is never overwritten.
Word highlighting, automatic caption retiming after later main-clip reorder/speed
changes, SRT/VTT interchange and persistent caption jobs are not implemented.

## Verification

Host tests cover routing/missing keys, endpoint validation, request formats, timed
result rejection, fallback/cache/cancellation, source/chunk mapping, PCM resampling/
gaps, schema migration, folded groups, active-raster release, shared style/selection
bounds, overlapping batching and one-transaction persistent Undo/Redo. Server tests
stub recognition for auth, WAV/upload limits, response shape, busy errors, sanitized
failures and health without loading weights.

These do not prove live recognition, deployment resources or handset performance.
Phone acceptance should cover Telugu/mixed speech/names/pauses/music; main/overlay
speech; trim/speed/source joins; cancellation/restart/cache; background/outline;
touch editing/group styling; Undo/reopen and MP4 export parity.

## References checked 18 October 2026

- [Groq translation and formats](https://console.groq.com/docs/speech-to-text)
- [Groq account rate limits](https://console.groq.com/docs/rate-limits)
- [Whisper translation API](https://developers.openai.com/api/reference/resources/audio/subresources/translations/methods/create)
- [Whisper pricing](https://developers.openai.com/api/docs/models/whisper-1)
- [Gemini audio](https://ai.google.dev/gemini-api/docs/audio)
- [Gemini generateContent](https://ai.google.dev/api/generate-content)
- [Gemini model](https://ai.google.dev/gemini-api/docs/models/gemini-3.1-flash-lite)
- [Gemini pricing](https://ai.google.dev/gemini-api/docs/pricing)
- [faster-whisper](https://github.com/SYSTRAN/faster-whisper)
- [Render free limits](https://render.com/docs/free)
- [Kaggle sessions](https://www.kaggle.com/docs/notebooks)


## Shared tracks and capitalization (0.17 / native 12)

See [shared tracks and caption controls](PACKED-TRACKS.md). Title.capitalize is a
reversible display flag; missing values are false and existing captions preserve
case. Newly generated captions default to true. Recognition-cache phrases and raw
Title.text remain unchanged. Caption styles is now the default Captions tab for
existing groups and autosaves changed style fields across the chosen group.
