package com.cutagent.editor.model

import kotlinx.serialization.Serializable
import kotlin.math.*

@Serializable data class ClipTransition(val rightId: String="",val preset: String="none",val durationUs: Long=400_000)
data class TransitionPose(val amount: Float=0f,val white: Float=0f,val scale: Float=1f,
    val x: Float=0f,val y: Float=0f,val rotation: Float=0f,val blur: Float=0f,val pixel: Float=0f,
    val chromatic: Float=0f,val reveal: Int=0,val progress: Float=0f,val strength: Float=0f,
    val wrap: Boolean=false,val streakX: Float=0f,val streakY: Float=0f,val zoomStreak: Float=0f)
data class TransitionPack(val id: String,val name: String,val presets: List<Pair<String,String>>)
/** Boundary effects use half their duration on each side of the cut. No overlap
 * or retiming: caption/audio/layer timestamps and the edit length stay intact. */
object ClipTransitions {
    val packs=listOf(
        TransitionPack("classic","Classic",listOf("fade_black" to "Fade through black","flash_white" to "Flash white","zoom_fade" to "Zoom fade","photo_crossfade" to "Photo crossfade")),
        TransitionPack("camera","Camera",listOf("zoom_out" to "Pull back","push_left" to "Push left","push_right" to "Push right",
            "push_up" to "Push up","push_down" to "Push down","spin_left" to "Spin left","spin_right" to "Spin right","shake" to "Shake")),
        TransitionPack("reveal","Reveal",listOf("wipe_left" to "Wipe left","wipe_right" to "Wipe right","wipe_up" to "Wipe up","wipe_down" to "Wipe down",
            "iris" to "Iris","shutter_horizontal" to "Horizontal shutter","shutter_vertical" to "Vertical shutter")),
        TransitionPack("stylized","Stylized",listOf("blur" to "Soft blur","pixelate" to "Pixelate","rgb_split" to "RGB split")),
        TransitionPack("punch","Punch",listOf("whip_left" to "Whip left","whip_right" to "Whip right","whip_up" to "Whip up","whip_down" to "Whip down",
            "zoom_punch" to "Zoom punch","flash_zoom" to "Flash zoom","glitch_cut" to "Glitch cut")))
    val presets=listOf("none" to "None")+packs.flatMap {it.presets}
    fun join(p: Project,leftId: String): Pair<Placement,Placement>? {
        val places=p.placements();val index=places.indexOfFirst {it.clip.id==leftId}
        return if(index>=0 && index<places.lastIndex) places[index] to places[index+1] else null
    }
    fun duration(left: Clip,right: Clip)=minOf(left.transition.durationUs,left.durationUs,right.durationUs)
    fun set(p: Project,leftId: String,preset: String,durationUs: Long): Project {
        val (left,right)=requireNotNull(join(p,leftId)) {"This clip join no longer exists"}
        require(preset in presets.map {it.first} && durationUs in 50_000L..2_000_000L)
        return p.copy(clips=p.clips.map {if(it.id!=leftId) it else it.copy(transition=if(preset=="none") ClipTransition() else ClipTransition(right.clip.id,preset,durationUs))})
    }
    fun prune(p: Project)=p.copy(clips=p.clips.mapIndexed {index,clip ->
        if(clip.transition.preset!="none" && p.clips.getOrNull(index+1)?.id!=clip.transition.rightId) clip.copy(transition=ClipTransition()) else clip
    })
    fun pose(p: Project,clipId: String,timeUs: Long,draft: Clip?=null): TransitionPose {
        val i=p.clips.indexOfFirst {it.id==clipId};if(i<0) return TransitionPose()
        fun current(clip: Clip)=draft?.takeIf {it.id==clip.id} ?:clip
        val clip=current(p.clips[i])
        fun edge(left: Clip,right: Clip,distance: Long,incoming: Boolean): TransitionPose {
            val transition=left.transition
            if(transition.preset=="none" || transition.rightId!=right.id) return TransitionPose()
            if(transition.preset=="photo_crossfade") return TransitionPose()
            val half=(duration(left,right)/2).coerceAtLeast(1)
            val x=(1-distance.toDouble()/half).coerceIn(0.0,1.0).toFloat()
            val amount=x*x*(3-2*x)
            if(amount==0f) return TransitionPose()
            val sign=if(incoming) 1f else -1f
            val base=TransitionPose(amount=amount,strength=amount)
            val rush=x*x*x  // the move builds into the cut and lands out of it; the frame stays full, no fade
            fun whip(dx: Float,dy: Float)=base.copy(amount=0f,x=sign*dx*2*rush,y=sign*dy*2*rush,wrap=true,streakX=abs(dx)*.11f*rush,streakY=abs(dy)*.11f*rush)
            return when(transition.preset) {
                "whip_left" ->whip(1f,0f)
                "whip_right" ->whip(-1f,0f)
                "whip_up" ->whip(0f,1f)
                "whip_down" ->whip(0f,-1f)
                "zoom_punch" ->base.copy(amount=0f,scale=if(incoming) 1-.42f*rush else 1+1.3f*rush,wrap=true,zoomStreak=.22f*rush,chromatic=.007f*rush)
                "flash_zoom" ->base.copy(amount=rush,white=1f,scale=1+.32f*amount,wrap=true,zoomStreak=.1f*rush)
                "glitch_cut" ->base.copy(amount=0f,x=(if((x*6).toInt()%2==0) 1 else -1)*.07f*amount,pixel=1+22*rush,chromatic=.03f*amount,wrap=true)
                "flash_white" ->base.copy(white=1f)
                "zoom_fade" ->base.copy(scale=1+.22f*amount)
                "zoom_out" ->base.copy(scale=1-.35f*amount)
                "push_left" ->base.copy(x=sign*.8f*amount)
                "push_right" ->base.copy(x=-sign*.8f*amount)
                "push_up" ->base.copy(y=-sign*.8f*amount)
                "push_down" ->base.copy(y=sign*.8f*amount)
                "spin_left" ->base.copy(rotation=-sign*45*amount,scale=1+.3f*amount)
                "spin_right" ->base.copy(rotation=sign*45*amount,scale=1+.3f*amount)
                "shake" ->base.copy(x=sin(x*PI.toFloat()*8)*.12f*amount*(1-x),y=cos(x*PI.toFloat()*6)*.06f*amount*(1-x))
                "blur" ->base.copy(blur=18*amount)
                "pixelate" ->base.copy(pixel=1+63*amount)
                "rgb_split" ->base.copy(chromatic=.025f*amount)
                "wipe_left","wipe_right","wipe_up","wipe_down","iris","shutter_horizontal","shutter_vertical" ->
                    base.copy(amount=0f,reveal=listOf("wipe_left","wipe_right","wipe_up","wipe_down","iris","shutter_horizontal","shutter_vertical").indexOf(transition.preset)+1,progress=amount)
                else ->base
            }
        }
        val incoming=p.clips.getOrNull(i-1)?.let {edge(current(it),clip,timeUs,true)} ?:TransitionPose()
        val outgoing=p.clips.getOrNull(i+1)?.let {edge(clip,current(it),clip.durationUs-timeUs,false)} ?:TransitionPose()
        return if(incoming.strength>outgoing.strength) incoming else outgoing
    }
    fun validate(p: Project) {p.clips.forEachIndexed {index,clip ->
        val t=clip.transition
        require(t.preset in presets.map {it.first} && t.durationUs in 50_000L..2_000_000L) {"Invalid transition"}
        require(if(t.preset=="none") t.rightId.isEmpty() else p.clips.getOrNull(index+1)?.id==t.rightId) {"Transition must connect adjacent clips"}
    }}
}
