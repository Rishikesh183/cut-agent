package com.cutagent.editor.model

import kotlinx.serialization.Serializable
import kotlin.math.*

@Serializable data class Background(val style: String="solid",val color: String="#000000",
    val secondColor: String="#6941C6",val angle: Float=90f)
data class BackgroundPreset(val name: String,val background: Background)
object Backgrounds {
    const val DEFAULT_DURATION=5*SECOND
    const val MAX_DURATION=24*60*60*SECOND
    val defaultCanvas=CanvasDimensions(720,1280)
    val presets=listOf(
        BackgroundPreset("Black",Background(color="#000000")),
        BackgroundPreset("White",Background(color="#FFFFFF")),
        BackgroundPreset("Slate",Background(color="#253044")),
        BackgroundPreset("Cream",Background(color="#FFF0D4")),
        BackgroundPreset("Ocean",Background("linear","#123C69","#35D0BA",90f)),
        BackgroundPreset("Sunset",Background("linear","#FF6A88","#FFCB70",135f)),
        BackgroundPreset("Violet",Background("linear","#4B2E83","#C77DFF",45f)),
        BackgroundPreset("Midnight",Background("linear","#080B14","#465B92",90f)))
    fun validate(b: Background) {
        require(b.style in listOf("solid","linear")) {"Choose Solid or Gradient"}
        require(listOf(b.color,b.secondColor).all {Regex("#[0-9A-Fa-f]{6}").matches(it)}) {"Use colors in #RRGGBB format"}
        require(b.angle in 0f..360f) {"Gradient direction must be 0–360 degrees"}
    }
    fun label(b: Background)=presets.firstOrNull {it.background==b}?.name?.let {"$it background"}
        ?: if(b.style=="linear") "Gradient background" else "Solid ${b.color}"
    fun append(p: Project,background: Background): Project {
        validate(background)
        val output=if(p.clips.isEmpty() && p.output.ratio=="original") p.output.copy(width=720,height=1280,ratio="9:16") else p.output
        return p.copy(clips=p.clips+Clip(outUs=DEFAULT_DURATION,background=background),output=output)
    }
    fun resize(p: Project,id: String,durationUs: Long): Project {
        val clip=p.clips.first {it.id==id}
        require(clip.background!=null)
        require(durationUs>=MIN_CLIP && durationUs<=MAX_DURATION-clip.inUs) {"Background duration must be at least 0.05 seconds and within 24 hours"}
        return Edits.trim(p,id,clip.inUs,clip.inUs+durationUs)
    }
    // Shared reference for the GPU/UI gradient: 0° left→right, 90° top→bottom.
    fun progress(x: Float,y: Float,angle: Float): Float {
        val radians=angle*PI.toFloat()/180;val dx=cos(radians);val dy=sin(radians)
        return (.5f+((x-.5f)*dx+(y-.5f)*dy)/(abs(dx)+abs(dy))).coerceIn(0f,1f)
    }
}
