package com.cutagent.editor.model

import kotlinx.serialization.Serializable
import java.util.Locale
import kotlin.math.*

@Serializable data class PointEffect(val id: String=newId(),val preset: String="flash",val timeUs: Long=0,
    val durationUs: Long=300_000,val amount: Float=.7f,val phaseStart: Float=0f,val phaseEnd: Float=1f)
data class PointPose(val flash: Float=0f,val x: Float=0f,val y: Float=0f,val scale: Float=1f)
object PointEffects {
    fun validate(events: List<PointEffect>,duration: Long) {
        require(events.size<=100 && events.map {it.id}.distinct().size==events.size)
        events.forEach {require(it.id.isNotBlank() && it.preset in listOf("flash","shake") && it.timeUs>=0 &&
            it.durationUs>=1 && it.timeUs<=duration-it.durationUs && it.amount in 0f..1f &&
            it.phaseStart in 0f..1f && it.phaseEnd in 0f..1f && it.phaseEnd>it.phaseStart) {"Keep point effects inside the clip/layer"}}
    }
    fun at(events: List<PointEffect>,time: Long): PointPose {
        var flash=0f;var x=0f;var y=0f;var scale=1f
        events.forEach {e ->if(time>=e.timeUs && time<e.timeUs+e.durationUs) {
            val p=e.phaseStart+(e.phaseEnd-e.phaseStart)*(time-e.timeUs).toDouble()/e.durationUs
            val envelope=(sin(PI*p)*e.amount).toFloat()
            if(e.preset=="flash") flash=1-(1-flash)*(1-envelope)
            else {x+=sin(p*PI*16).toFloat()*.055f*envelope;y+=sin(p*PI*22).toFloat()*.035f*envelope;scale+=.08f*envelope}
        }}
        return PointPose(flash.coerceIn(0f,1f),x,y,scale)
    }
    fun crop(events: List<PointEffect>,from: Long,to: Long)=events.mapNotNull {e ->
        val a=max(from,e.timeUs);val b=min(to,e.timeUs+e.durationUs)
        if(b<=a) null else e.copy(timeUs=a-from,durationUs=b-a,
            phaseStart=e.phaseStart+(e.phaseEnd-e.phaseStart)*(a-e.timeUs).toFloat()/e.durationUs,
            phaseEnd=e.phaseStart+(e.phaseEnd-e.phaseStart)*(b-e.timeUs).toFloat()/e.durationUs)
    }
    fun retime(events: List<PointEffect>,factor: Double)=events.mapNotNull {
        val a=(it.timeUs*factor).roundToLong();val b=((it.timeUs+it.durationUs)*factor).roundToLong()
        if(b<=a) null else it.copy(timeUs=a,durationUs=b-a)
    }
}

/** Frame/shadow dimensions are design pixels at canvas height 720, before motion scaling. */
@Serializable data class PhotoFrame(val border: Float=0f,val bottom: Float=0f,val color: String="#FFFFFF",
    val shadowOpacity: Float=0f,val shadowBlur: Float=16f,val shadowX: Float=0f,val shadowY: Float=8f,val shadowColor: String="#000000")
object PhotoFrames {
    fun validate(f: PhotoFrame) {require(f.border in 0f..80f && f.bottom in 0f..160f && f.shadowOpacity in 0f..1f &&
        f.shadowBlur in 0f..80f && f.shadowX in -80f..80f && f.shadowY in -80f..80f &&
        listOf(f.color,f.shadowColor).all {Regex("#[0-9A-Fa-f]{6}").matches(it)}) {"Invalid photo frame or shadow"}}
    val polaroid=PhotoFrame(border=10f,bottom=32f,shadowOpacity=.5f)
}

@Serializable data class TextCounter(val from: Double=0.0,val to: Double=100.0,val decimals: Int=0,val prefix: String="",val suffix: String="")
object TextCounters {
    fun validate(c: TextCounter) {require(c.from.isFinite() && c.to.isFinite() && abs(c.from)<=1e12 && abs(c.to)<=1e12 &&
        c.decimals in 0..3 && c.prefix.length<=100 && c.suffix.length<=100) {"Invalid counter values"}}
    fun text(c: TextCounter,progress: Double)=c.prefix+String.format(Locale.US,"%.${c.decimals}f",c.from+(c.to-c.from)*progress.coerceIn(0.0,1.0))+c.suffix
    fun at(title: Title,time: Long): Title {
        if(title.entrance.preset!="count_up") return title
        val span=min(title.entrance.durationUs,(title.endUs-title.startUs)/2).coerceAtLeast(1)
        val u=((time-title.startUs).toDouble()/span).coerceIn(0.0,1.0)
        return title.copy(text=text(title.counter,Motion.ease(u.toFloat(),"ease_out").toDouble()))
    }
    fun final(title: Title)=if(title.entrance.preset=="count_up") title.copy(text=text(title.counter,1.0)) else title
}
