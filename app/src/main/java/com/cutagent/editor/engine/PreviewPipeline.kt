@file:Suppress("UnstableApiUsage")
package com.cutagent.editor.engine

import android.content.Context
import com.cutagent.editor.model.Project
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.VideoGraph
import androidx.media3.effect.MultipleInputVideoGraph
import androidx.media3.effect.DefaultVideoFrameProcessor
import androidx.media3.effect.SingleInputVideoGraph
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.image.BitmapFactoryImageDecoder
import androidx.media3.transformer.Composition
import androidx.media3.transformer.CompositionPlayer

// Several motion clips plus dense titles are expensive to seek on midrange phones.
internal fun initialPreviewEdge(project: Project): Int =
    if (project.images.size >= 16 || project.titles.size >= 60 &&
        (project.clips.size >= 4 || project.images.size >= 4)) 960 else 1280

@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class,androidx.media3.common.util.ExperimentalApi::class])
object PreviewPipeline {
    fun canRedraw(composition: Composition)=composition.sequences.count {C.TRACK_TYPE_VIDEO in it.trackTypes}==1
    fun videoGraphFactory(composition: Composition,replayCache: Boolean=true): VideoGraph.Factory =
        if(!canRedraw(composition)) MultipleInputVideoGraph.Factory()
        else SingleInputVideoGraph.Factory(DefaultVideoFrameProcessor.Factory.Builder().setEnableReplayableCache(replayCache).build())

    fun create(context: Context,composition: Composition,replayCache: Boolean=true): CompositionPlayer =
        CompositionPlayer.Builder(context).setAudioAttributes(AudioAttributes.DEFAULT,true)
            // Local media can start after a small buffer. Keep normal buffering
            // after underruns and reusable compressed samples for short back seeks.
            .setLoadControl(DefaultLoadControl.Builder()
                .setBufferDurationsMsForLocalPlayback(
                    DefaultLoadControl.DEFAULT_MIN_BUFFER_FOR_LOCAL_PLAYBACK_MS,
                    DefaultLoadControl.DEFAULT_MAX_BUFFER_FOR_LOCAL_PLAYBACK_MS,
                    200,
                    DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_FOR_LOCAL_PLAYBACK_MS,
                )
                .setBackBuffer(2_000, false)
                .build())
            // Layered edits mix blank/image periods, video and continuous voice audio.
            // Allow audio/video renderers to advance independently across their period
            // boundaries instead of blocking each other while the compositor drains.
            .setPerStreamMediaProgressionEnabled(!canRedraw(composition))
            .setImageDecoderFactory(BitmapFactoryImageDecoder.Factory(context).setMaxOutputSize(1448))
            .experimentalSetEnableReplayableCache(canRedraw(composition) && replayCache)
            .setVideoGraphFactory(videoGraphFactory(composition,replayCache)).build()

    fun graphicsAllocationFailure(error: Throwable): Boolean {
        val seen=mutableSetOf<Throwable>();var cause: Throwable?=error
        while(cause!=null && seen.add(cause)) {
            val message=cause.message.orEmpty().lowercase()
            if("0x3003" in message || "egl_bad_alloc" in message) return true
            cause=cause.cause
        }
        return false
    }

    fun errorMessage(error: Throwable): String {
        val seen=mutableSetOf<Throwable>()
        var cause=error
        while(seen.add(cause)) {
            val next=cause.cause ?: break
            if(next in seen) break
            cause=next
        }
        val detail=cause.message?.takeIf {it.isNotBlank()} ?: cause.javaClass.simpleName
        val code=(error as? PlaybackException)?.errorCodeName
        return "Preview: $detail"+(code?.let {" ($it)"} ?: "")
    }
}
