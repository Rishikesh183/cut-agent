package com.cutagent.editor.engine

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.ColorSpace
import androidx.media3.common.OverlaySettings
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.StaticOverlaySettings
import com.cutagent.editor.model.*
import java.io.File
import kotlin.math.*

@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class])
class TimedImage(private val layer: ImageLayer,private val source: Source,private val output: Output,private val draft: (() -> OverlayDraft?)?=null): BitmapOverlay() {
    private var cached: Bitmap?=null
    private val transparent=OverlayPlaceholder()
    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        if(presentationTimeUs !in layer.startUs until layer.endUs) {
            cached?.recycle();cached=null;return transparent.get()
        }
        cached?.let {return it}
        try {
            val decoded=ImageDecoder.decodeBitmap(ImageDecoder.createSource(File(source.path))) {decoder,info,_ ->
                decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
                val w=info.size.width;val h=info.size.height
                val targetWidth=output.width*layer.width/layer.crop.width
                // Bound a decoded image to 8 MiB. Decode only on activation, never per video frame.
                val factor=minOf(1.0,(targetWidth/w).toDouble(),sqrt(2_097_152.0/(w.toDouble()*h)),4096.0/max(w,h))
                decoder.setTargetSize(max(1,(w*factor).roundToInt()),max(1,(h*factor).roundToInt()))
            }
            val x=(decoded.width*layer.crop.left).roundToInt().coerceIn(0,decoded.width-1)
            val y=(decoded.height*layer.crop.top).roundToInt().coerceIn(0,decoded.height-1)
            val w=(decoded.width*layer.crop.width).roundToInt().coerceIn(1,decoded.width-x)
            val h=(decoded.height*layer.crop.height).roundToInt().coerceIn(1,decoded.height-y)
            val bitmap=Bitmap.createBitmap(decoded,x,y,w,h)
            if(bitmap!==decoded) decoded.recycle()
            cached=bitmap;return bitmap
        } catch(e: Exception) {throw VideoFrameProcessingException.from(e)}
    }
    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
        val visual=draft?.invoke()?.image?.takeIf {it.id==layer.id} ?: layer
        val active=presentationTimeUs in layer.startUs until layer.endUs
        val scale=if(active) output.width*visual.width/(cached?.width ?: 1) else 1f
        return StaticOverlaySettings.Builder().setAlphaScale(if(active) layer.opacity else 0f)
            .setBackgroundFrameAnchor(visual.x*2-1,1-visual.y*2).setScale(scale,scale)
            .setRotationDegrees(-layer.rotation).build()
    }
    override fun release() {try {super.release()} finally {cached?.recycle();cached=null;transparent.release()}}
}
