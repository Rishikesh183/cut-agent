package com.cutagent.editor.model

import kotlin.math.*
import java.util.Locale

data class WheelColor(val hue: Float,val saturation: Float,val value: Float) {
    fun hex(): String {
        val h=((hue%360)+360)%360/60;val c=value*saturation;val x=c*(1-abs(h%2-1));val m=value-c
        val rgb=when(h.toInt()) {0 ->floatArrayOf(c,x,0f);1 ->floatArrayOf(x,c,0f);2 ->floatArrayOf(0f,c,x);3 ->floatArrayOf(0f,x,c);4 ->floatArrayOf(x,0f,c);else ->floatArrayOf(c,0f,x)}
        return rgb.joinToString("",prefix="#") {String.format(Locale.US,"%02X",((it+m)*255).roundToInt().coerceIn(0,255))}
    }
    fun at(x: Float,y: Float,radius: Float)=copy(hue=((atan2(y,x)*180/PI.toFloat())+360)%360,saturation=(hypot(x,y)/radius.coerceAtLeast(1f)).coerceIn(0f,1f))
    companion object {
        fun parse(hex: String): WheelColor {
            require(Regex("#[0-9A-Fa-f]{6}").matches(hex))
            val n=hex.drop(1).toLong(16);val r=((n shr 16) and 255)/255f;val g=((n shr 8) and 255)/255f;val b=(n and 255)/255f
            val hi=max(r,max(g,b));val lo=min(r,min(g,b));val d=hi-lo
            val h=if(d==0f) 0f else when(hi) {r ->60*((g-b)/d%6);g ->60*((b-r)/d+2);else ->60*((r-g)/d+4)}
            return WheelColor((h+360)%360,if(hi==0f) 0f else d/hi,hi)
        }
    }
}
