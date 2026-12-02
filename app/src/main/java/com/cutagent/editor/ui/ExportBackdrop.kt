package com.cutagent.editor.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import kotlin.math.max
import kotlin.math.roundToInt

/** Static low-resolution backdrop for Android 10/11, where Compose blur is unavailable. */
internal object ExportBackdrop {
    fun capture(view: View): Bitmap? {
        val root=view.rootView
        if(root.width<=0 || root.height<=0) return null
        val scale=minOf(1f,360f/max(root.width,root.height))
        val bitmap=Bitmap.createBitmap((root.width*scale).roundToInt().coerceAtLeast(1),
            (root.height*scale).roundToInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
        return try {
            val canvas=Canvas(bitmap);canvas.drawColor(android.graphics.Color.BLACK);canvas.scale(scale,scale);root.draw(canvas)
            bitmap
        } catch(_: Exception) {bitmap.recycle();null}
    }
    fun blur(bitmap: Bitmap): Bitmap {
        val w=bitmap.width;val h=bitmap.height;val radius=5;val span=radius*2+1
        val pixels=IntArray(w*h);val scratch=IntArray(w*h)
        bitmap.getPixels(pixels,0,w,0,0,w,h)
        fun channel(value: Int,shift: Int)=(value ushr shift) and 255
        repeat(2) {
            for(y in 0 until h) {
                var red=0;var green=0;var blue=0
                for(dx in -radius..radius) {val c=pixels[y*w+dx.coerceIn(0,w-1)];red+=channel(c,16);green+=channel(c,8);blue+=channel(c,0)}
                for(x in 0 until w) {
                    scratch[y*w+x]=(255 shl 24) or ((red/span) shl 16) or ((green/span) shl 8) or (blue/span)
                    val before=pixels[y*w+(x-radius).coerceIn(0,w-1)];val after=pixels[y*w+(x+radius+1).coerceIn(0,w-1)]
                    red+=channel(after,16)-channel(before,16);green+=channel(after,8)-channel(before,8);blue+=channel(after,0)-channel(before,0)
                }
            }
            for(x in 0 until w) {
                var red=0;var green=0;var blue=0
                for(dy in -radius..radius) {val c=scratch[dy.coerceIn(0,h-1)*w+x];red+=channel(c,16);green+=channel(c,8);blue+=channel(c,0)}
                for(y in 0 until h) {
                    pixels[y*w+x]=(255 shl 24) or ((red/span) shl 16) or ((green/span) shl 8) or (blue/span)
                    val before=scratch[(y-radius).coerceIn(0,h-1)*w+x];val after=scratch[(y+radius+1).coerceIn(0,h-1)*w+x]
                    red+=channel(after,16)-channel(before,16);green+=channel(after,8)-channel(before,8);blue+=channel(after,0)-channel(before,0)
                }
            }
        }
        bitmap.setPixels(pixels,0,w,0,0,w,h);return bitmap
    }
}
