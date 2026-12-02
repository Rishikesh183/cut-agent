package com.cutagent.editor.engine

import android.graphics.Bitmap

/** Media3 releases shaders when an input's effects change, then reuses their Effect objects.
 * A released overlay must therefore be able to allocate pixels again on the next stream. */
internal class OverlayPlaceholder {
    private var bitmap: Bitmap?=null
    fun get(): Bitmap = bitmap ?: Bitmap.createBitmap(1,1,Bitmap.Config.ARGB_8888).also {bitmap=it}
    fun release() {bitmap?.recycle();bitmap=null}
}
