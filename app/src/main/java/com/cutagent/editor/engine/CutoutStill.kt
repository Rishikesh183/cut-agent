package com.cutagent.editor.engine

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import com.cutagent.editor.model.Cutouts
import com.cutagent.editor.model.ImageLayer
import com.cutagent.editor.model.Source
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import java.util.concurrent.TimeUnit
import kotlin.math.*

/** One frame of a moving cut-out, for preview only. */
internal object CutoutStill {
    private const val LONGEST_EDGE=1024
    fun stands(layer: ImageLayer,source: Source?)=source?.image==false && layer.cutout.mode!="off" && (layer.muted || layer.volume==0f)
    fun load(source: Source,layer: ImageLayer): Bitmap {
        val frame=frame(source,layer)
        return try {cut(frame,layer)} catch(_: Exception) {frame}  // a plain frame beats a stopped preview
    }
    private fun frame(source: Source,layer: ImageLayer): Bitmap {
        val retriever=MediaMetadataRetriever()
        try {
            retriever.setDataSource(source.path)
            val picture=checkNotNull(retriever.getFrameAtTime(layer.inUs+layer.sourceSpanUs/2,MediaMetadataRetriever.OPTION_CLOSEST_SYNC)) {"No frame in ${source.name}"}
            val scale=min(1f,LONGEST_EDGE.toFloat()/max(picture.width,picture.height))
            val fitted=Bitmap.createScaledBitmap(picture,max(1,(picture.width*scale).roundToInt()),max(1,(picture.height*scale).roundToInt()),true)
            return fitted.copy(Bitmap.Config.ARGB_8888,true)
        } finally {retriever.release()}
    }
    private fun cut(frame: Bitmap,layer: ImageLayer): Bitmap {
        val segmenter=Segmentation.getClient(SelfieSegmenterOptions.Builder().setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE).build())
        try {
            val result=Tasks.await(segmenter.process(InputImage.fromBitmap(frame,0)),30,TimeUnit.SECONDS)
            val buffer=result.buffer.apply {rewind()}
            val pixels=IntArray(frame.width*frame.height)
            frame.getPixels(pixels,0,frame.width,0,0,frame.width,frame.height)
            for(i in pixels.indices) pixels[i]=(pixels[i] and 0xFFFFFF) or ((Cutouts.coverage(buffer.float,layer.cutout)*255).roundToInt() shl 24)
            return Bitmap.createBitmap(pixels,frame.width,frame.height,Bitmap.Config.ARGB_8888)
        } finally {segmenter.close()}
    }
}
