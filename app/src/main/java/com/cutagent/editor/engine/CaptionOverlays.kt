@file:Suppress("UnstableApiUsage")
package com.cutagent.editor.engine

import android.graphics.Bitmap
import androidx.media3.common.OverlaySettings
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.effect.TextureOverlay
import com.cutagent.editor.model.*

/** Contiguous nonoverlapping text items share one GPU texture. Overlapping edits split
 * into separate batches in original z-order; no caption is hidden to meet a budget. */
@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class])
internal fun titleOverlays(titles: List<Title>,output: Output,draft: (() -> OverlayDraft?)?,live: (() -> Project)?): List<TextureOverlay> {
    val batches=TitleTracks.batches(titles)
    return batches.map {if(it.size==1) TimedTitle(it.single(),output,draft,live) else TimedCaptionSequence(it,output,draft,live)}
}

@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class])
internal class TimedCaptionSequence(private val titles: List<Title>,private val output: Output,
    private val draft: (() -> OverlayDraft?)?,private val live: (() -> Project)?): BitmapOverlay() {
    private val ids=titles.map {it.id}.toSet()
    private var snapshot: List<Title>?=null
    private var sorted=titles.sortedBy {it.startUs}
    private var active: Title?=null
    private var renderer: TimedTitle?=null
    private val transparent=OverlayPlaceholder()
    private fun at(time: Long): Title? {
        val list=live?.invoke()?.titles
        if(list!=null && list!==snapshot) {sorted=list.filter {it.id in ids}.sortedBy {it.startUs};snapshot=list}
        val candidate=draft?.invoke()?.title?.takeIf {it.id in ids && time>=it.startUs && time<it.endUs}
        if(candidate!=null) return candidate
        val index=sorted.binarySearch {title ->if(title.startUs>time) 1 else if(title.endUs<=time) -1 else 0}
        return sorted.getOrNull(index)
    }
    private fun select(time: Long): TimedTitle? {
        val value=at(time)
        if(value?.id!=active?.id || (value!=null && renderer==null)) {
            renderer?.release();renderer=null
            if(value!=null) renderer=TimedTitle(value,output,draft,live)
        }
        active=value
        return renderer
    }
    override fun getBitmap(presentationTimeUs: Long)=select(presentationTimeUs)?.getBitmap(presentationTimeUs) ?: transparent.get()
    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings =at(presentationTimeUs)?.let {titleOverlaySettings(it,presentationTimeUs)}
        ?:StaticOverlaySettings.Builder().setAlphaScale(0f).build()
    override fun release() {
        try {super.release()} finally {
            renderer?.release();renderer=null;active=null;transparent.release()
        }
    }
}
