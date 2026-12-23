package com.cutagent.editor.model

import kotlin.math.abs
import kotlin.math.roundToLong

/** A structural edit and the cursor that belongs to its new time base. */
internal data class TimelineCut(val project: Project, val selected: String?, val positionUs: Long) {
    companion object {
        fun delete(p: Project, id: String, position: Long): TimelineCut {
            val removed = p.placements().find { it.clip.id == id }
            val next = Edits.delete(p, id)
            val time = when {
                removed == null || position < removed.startUs -> position
                position < removed.endUs -> removed.startUs
                else -> position - removed.clip.durationUs
            }.coerceIn(0, next.durationUs)
            val selection = next.placements().firstOrNull { time < it.endUs }?.clip ?: next.clips.lastOrNull()
            return TimelineCut(next, selection?.id, time)
        }

        fun canSplit(p: Project, id: String?, position: Long): Boolean {
            p.images.find { it.id == id }?.let {
                return position - it.startUs >= MIN_CLIP && it.endUs - position >= MIN_CLIP
            }
            if (p.clips.none { it.id == id }) return false
            var local = position
            for (clip in p.clips) {
                if (local < clip.durationUs) {
                    val source = (local * clip.speed.toDouble()).roundToLong()
                    return source >= MIN_CLIP && clip.outUs - clip.inUs - source >= MIN_CLIP
                }
                local -= clip.durationUs
            }
            return false
        }

        fun split(p: Project, id: String, position: Long): TimelineCut {
            val overlay = p.images.indexOfFirst { it.id == id }
            if (overlay >= 0) {
                val next = Layers.split(p, id, position)
                return TimelineCut(next, next.images[overlay + 1].id, position)
            }
            // Scrubbing or playback can carry the cursor past the original selection.
            val target = p.placements().firstOrNull { position in it.startUs until it.endUs }
                ?: error("Move the playhead inside a clip to split")
            val next = Edits.split(p, target.clip.id, position)
            val right = next.placements()[p.clips.indexOf(target.clip) + 1]
            return TimelineCut(next, right.clip.id, right.startUs)
        }

        fun trim(p: Project, draft: Clip, left: Boolean): TimelineCut {
            val next = Edits.trim(p, draft.id, draft.inUs, draft.outUs)
            val place = next.placements().first { it.clip.id == draft.id }
            // A cut is half-open. Keep the last visible frame of a right trim on screen.
            val time = if (left) place.startUs else TrimFrame.lastFrame(place.startUs, place.endUs, p.output.fps)
            return TimelineCut(next, draft.id, time)
        }

        /** Drag in project time, trim in original source time. Magnet at a matching split. */
        fun edge(clip: Clip, left: Boolean, deltaUs: Long, limitUs: Long, neighbor: Clip?, snapUs: Long): Clip {
            val change = (deltaUs * clip.speed.toDouble()).roundToLong()
            val match = neighbor?.takeIf { clip.sourceId.isNotEmpty() && it.sourceId == clip.sourceId }
            val join = if (left) match?.outUs else match?.inUs
            val old = if (left) clip.inUs else clip.outUs
            val raw = old + change
            val value = if (join != null && join != old && abs(raw - join) <= snapUs * clip.speed &&
                abs(raw - join) < abs(change)) join else raw
            return if (left) clip.copy(inUs = value.coerceIn(0, clip.outUs - MIN_CLIP))
            else clip.copy(outUs = value.coerceIn(clip.inUs + MIN_CLIP, limitUs))
        }
    }
}
