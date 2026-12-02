package com.cutagent.editor.model

import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

@Serializable data class Cutout(val mode: String="off",val threshold: Float=.5f,val softness: Float=.15f)
object Cutouts {
    fun validate(c: Cutout) {
        require(c.mode in listOf("off","people","background")) {"Unknown background removal mode"}
        require(c.threshold in .1f.. .9f && c.softness in .01f.. .4f) {"Invalid cutout edge settings"}
    }
    fun coverage(confidence: Float,c: Cutout): Float {
        if(c.mode=="off") return 1f
        val p=if(confidence.isFinite()) confidence else 0f
        val t=((p-(c.threshold-c.softness))/(2*c.softness)).coerceIn(0f,1f)
        val person=t*t*(3-2*t)
        return if(c.mode=="background") 1-person else person
    }
    fun maskByte(confidence: Float)=((if(confidence.isFinite()) confidence else 0f).coerceIn(0f,1f)*255).roundToInt().toByte()
    // GL input rows run bottom to top; inference must see the upright decoded frame.
    fun rgbaToArgb(rgba: ByteArray,width: Int,height: Int): IntArray {
        require(width>0 && height>0 && rgba.size==width*height*4)
        return IntArray(width*height) {i ->
            val p=((height-1-i/width)*width+i%width)*4
            ((rgba[p+3].toInt() and 255) shl 24) or ((rgba[p].toInt() and 255) shl 16) or
                ((rgba[p+1].toInt() and 255) shl 8) or (rgba[p+2].toInt() and 255)
        }
    }
}
