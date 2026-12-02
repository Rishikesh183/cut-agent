# Shared timeline tracks and caption controls (0.17)

Each Overlay, Text and Audio section partitions its items by time. Items are sorted
by start time with stable source-order ties; the first available track is reused
when its previous item ends at or before the next item starts. The number of rows
is the peak simultaneous item count for that type. Captions and manual text share
Text tracks. Folding/expanding never adds a second summary or per-caption rows.

Tracks are presentation only: saved item IDs, timings, overlay stacking and audio
routing are unchanged. Tap/double-tap resolves the bar under the finger. Hold a bar
to move that item, drag a selected edge to trim, or tap its right edge for Clip end /
Video end. Selected edges win when bars meet. Trim hit-testing uses the original
finger-down position, before Android's touch slop moves outside a narrow grip.

Consecutive nonoverlapping titles also share a TimedCaptionSequence texture, whether
they are generated captions or manual text. Batches keep original array order to
preserve overlapping z-order; they are not the same as time-sorted display tracks.
Changes to batch membership rebuild the renderer; styling and retiming that retain
membership update the live renderer. Pixels still release/reset correctly at cuts.

Captions opens Caption styles when a generated group exists, otherwise Generate
captions. Both tabs stay available. Caption styles selects a saved group and applies
changed fields across it through normal debounced autosave. Opening a mixed-style
group does not change it. Choosing a preset explicitly replaces its style and
entrance animation. Words, timing, position, other groups and manual text stay intact.
Individual-caption Style and the existing group position/animation commands remain.

Native schema 12 adds Title.capitalize (false when absent). v1-v11 documents and
history migrate to 12 without changing their appearance. New generated captions
default to true; recognition text is stored unchanged. Display uses Locale.ROOT
uppercase before text layout, word ranges, typewriter reveal and raster cache keys.
Preview, export and selection bounds share the same shaped text. Capitalize can be
changed before insertion, for a saved caption group, or for an individual title.
No recognition or API request is needed for styling/case/track changes.
