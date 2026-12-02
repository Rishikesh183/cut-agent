@file:Suppress("UnstableApiUsage")
package com.cutagent.editor.engine

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import com.cutagent.editor.captions.Captioning
import com.cutagent.editor.model.*
import java.io.File
import kotlin.math.roundToLong

/** Speech-source audio export. Explicit gaps keep the file aligned to project/SRT time.
 * No image/video loaders, video effects, speech provider or model is involved. */
@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class,androidx.media3.common.util.ExperimentalApi::class])
object AudioRenderPlan {
    fun build(p: Project,sources: Map<String,Source>,target: String): Composition {
        Validator.validate(p,sources)
        val sequence=EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
        var cursor=0L
        for(slice in Captioning.slices(p,sources,target).sortedBy {it.timelineStartUs}) {
            val source=sources.getValue(slice.sourceId)
            require(File(source.path).isFile) {"Missing source: ${source.name}"}
            require(slice.timelineStartUs>=cursor) {"Selected speech sources overlap"}
            if(slice.timelineStartUs>cursor) sequence.addGap(slice.timelineStartUs-cursor)
            val media=MediaItem.Builder().setUri(Uri.fromFile(File(source.path))).setMimeType(source.mime)
                .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionUs(slice.inUs).setEndPositionUs(slice.outUs).build()).build()
            sequence.addItem(EditedMediaItem.Builder(media).setDurationUs(source.durationUs).setRemoveVideo(true)
                .setSpeed(object: SpeedProvider {
                    override fun getSpeed(timeUs: Long)=slice.speed
                    override fun getNextSpeedChangeTimeUs(timeUs: Long)=C.TIME_UNSET
                }).build())
            cursor=slice.timelineStartUs+((slice.outUs-slice.inUs)/slice.speed.toDouble()).roundToLong()
        }
        require(cursor<=p.durationUs) {"Audio extends beyond the edit"}
        if(cursor<p.durationUs) sequence.addGap(p.durationUs-cursor)
        return Composition.Builder(listOf(sequence.build())).build()
    }
}
