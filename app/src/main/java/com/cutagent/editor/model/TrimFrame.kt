package com.cutagent.editor.model

import kotlin.math.roundToLong

/**
 * The player is still on the saved edit during a drag. Its clock, the original
 * source clock and the position after a ripple trim are three different times.
 */
internal data class TrimFrame(
    val id: String,
    val timelineUs: Long,
    val sourceUs: Long?,
    val outside: Boolean,
    val boundaryUs: Long,
    val left: Boolean,
) {
    companion object {
        // Media3 seeks in milliseconds. Flooring a 33,333 µs cut can put
        // the player back in the previous clip, even though the UI selected the next one.
        fun playerMs(p: Project, us: Long): Long {
            val target = us.coerceIn(0, (p.durationUs - 1_000).coerceAtLeast(0))
            val ms = target / 1_000
            if (target % 1_000 == 0L) return ms
            var boundary = 0L
            for (clip in p.clips) {
                boundary += clip.durationUs
                if (boundary > target) break
                if (boundary > ms * 1_000) return ms + 1
            }
            return ms
        }

        // Out points are exclusive. Sample the last retained project frame, never
        // the first frame of the following clip, even at a join or on a tiny clip.
        fun lastFrame(start: Long, end: Long, fps: Int): Long =
            (end - (SECOND.toDouble() / fps).roundToLong()).coerceAtLeast(start)

        fun main(saved: Placement, draft: Clip, left: Boolean, fps: Int): TrimFrame {
            val original = saved.clip
            val local = if (left) 0L else lastFrame(0, draft.durationUs, fps)
            val source = (draft.inUs + (local * draft.speed.toDouble()).roundToLong())
                .coerceIn(draft.inUs, draft.outUs - 1)
            val offset = ((source - original.inUs) / original.speed.toDouble()).roundToLong()
            val onTimeline = (saved.startUs + offset).coerceIn(saved.startUs, saved.endUs - 1)
            return TrimFrame(draft.id, onTimeline, source, source !in original.inUs until original.outUs,
                if (left) draft.inUs else draft.outUs, left)
        }

        fun layer(saved: LayerItem, draft: LayerItem, left: Boolean, fps: Int, video: ImageLayer?): TrimFrame {
            val time = if (left) draft.startUs else lastFrame(draft.startUs, draft.endUs, fps)
            val source = video?.let { (it.inUs + ((time - saved.startUs) * it.speed.toDouble()).roundToLong()).coerceAtLeast(0) }
            return TrimFrame(draft.id, time, source, source != null && time !in saved.startUs until saved.endUs,
                if (left) draft.startUs else draft.endUs, left)
        }

        // A single uncut shot can serve every subsequent seek, even if a drag
        // crosses the old edge repeatedly. No second player or overlay decoder.
        fun sourceProject(project: Project, id: String, sources: Map<String, Source>): Project? {
            val clip = project.clips.find { it.id == id } ?: project.images.find { it.id == id }?.let {
                it.asClip().copy(geometry = ClipGeometry(crop = it.crop, fitCrop = true))
            } ?: return null
            val source = sources[clip.sourceId]?.takeUnless { it.image } ?: return null
            val canvas = CanvasSize.resolve(project, sources)
            val shot = Clip(id = clip.id, sourceId = source.id, outUs = source.durationUs, muted = true,
                effects = clip.effects.copy(effect = "none"), geometry = clip.geometry,
                stretchX = clip.stretchX, stretchY = clip.stretchY)
            return Project(clips = listOf(shot), muted = true, output = project.output.copy(
                ratio = "custom", width = canvas.width, height = canvas.height))
        }
    }
}
