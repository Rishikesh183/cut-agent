package com.cutagent.editor.model

import kotlin.math.*

data class RulerScale(val step: Long,val frames: Boolean) {
    fun intervalUs(fps: Int)=step*SECOND.toDouble()/(if(frames) fps else 1)
}
data class RulerTick(val timeUs: Long,val label: String)
object TimelineViewport {
    fun x(timeUs: Long,startUs: Double,pixelsPerSecond: Double): Float=((timeUs-startUs)*pixelsPerSecond/SECOND).toFloat()
    fun time(x: Float,startUs: Double,pixelsPerSecond: Double): Long=(startUs+x*SECOND/pixelsPerSecond).roundToLong().coerceAtLeast(0)
    fun snap(us: Long,fps: Int): Long=((us.toDouble()*fps/SECOND).roundToLong()*SECOND.toDouble()/fps).roundToLong()
    // Empty space before/after the edit lets the playhead stay centered even at its boundaries.
    fun centeredStart(positionUs: Long,width: Float,rate: Double)=positionUs-width*.5*SECOND/rate
    fun scrub(positionUs: Long,deltaPixels: Float,rate: Double,durationUs: Long,fps: Int): Long=
        snap((positionUs-deltaPixels*SECOND/rate).roundToLong().coerceIn(0,durationUs),fps).coerceIn(0,durationUs)
    private fun niceCeiling(value: Double): Long {
        val power=10.0.pow(floor(log10(value.coerceAtLeast(1.0))))
        return (listOf(1.0,2.0,5.0,10.0).first {it*power>=value-1e-9}*power).roundToLong().coerceAtLeast(1)
    }
    fun ruler(rate: Double,fps: Int,labelSpacing: Float): RulerScale {
        val seconds=labelSpacing/rate
        return if(seconds>=1.0) RulerScale(niceCeiling(seconds),false)
            else RulerScale(niceCeiling(seconds*fps).coerceAtMost(fps.toLong()),true)
    }
    fun ticks(startUs: Double,width: Float,rate: Double,scale: RulerScale,fps: Int,durationUs: Long): List<RulerTick> {
        val interval=scale.intervalUs(fps)
        val first=floor(startUs/interval).toLong().coerceAtLeast(0)
        val last=ceil((startUs+width*SECOND/rate)/interval).toLong()
        if(last<first) return emptyList()
        return (first..min(last,first+200)).mapNotNull {index ->
            val us=(index*interval).roundToLong()
            if(us>durationUs) null else {
                val value=index*scale.step
                val label=if(!scale.frames) "${value}s" else {
                    val second=value/fps;val frame=value%fps
                    when {second==0L -> "${frame}f";frame==0L -> "${second}s";else -> "${second}s ${frame}f"}
                }
                RulerTick(us,label)
            }
        }
    }
}
