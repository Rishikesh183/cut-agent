package com.cutagent.editor.model

import kotlin.math.*

object Motion {
    val easings=listOf("linear","ease_in","ease_out","ease_in_out","back_in","back_out","back_in_out","hold")
    // Cropped Back segments can have out-of-range endpoints. Keep their raw values
    // so splitting preserves the curve; clamp physical alpha/blur only at rendering.
    fun validateExtra(k: MotionKey) {require(k.opacity in -1f..2f && k.blur in -1f..2f &&
        (k.maskX==null || k.maskX in -2f..3f) && (k.maskY==null || k.maskY in -2f..3f)) {"Invalid opacity, blur or mask key"}}
    fun ease(u: Float, kind: String): Float = when(kind) {
        "ease_in" -> u*u; "ease_out" -> 1-(1-u)*(1-u)
        "back_in" ->2.70158f*u*u*u-1.70158f*u*u
        "back_out" ->1+2.70158f*(u-1).pow(3)+1.70158f*(u-1).pow(2)
        "back_in_out" -> {val c=1.70158f*1.525f;if(u<.5f) (2*u).pow(2)*((c+1)*2*u-c)/2 else ((2*u-2).pow(2)*((c+1)*(2*u-2)+c)+2)/2}
        "ease_in_out" -> u*u*(3-2*u); "hold" -> if(u < 1f) 0f else 1f; else -> u
    }
    fun at(keys: List<MotionKey>, timeUs: Long,mask: Mask?=null): MotionKey {
        fun resolved(k: MotionKey)=if(mask==null) k else k.copy(maskX=k.maskX ?:mask.x,maskY=k.maskY ?:mask.y)
        if(keys.isEmpty()) return resolved(MotionKey(timeUs))
        if(timeUs <= keys.first().timeUs) return resolved(keys.first().copy(timeUs=timeUs))
        if(timeUs >= keys.last().timeUs) return resolved(keys.last().copy(timeUs=timeUs))
        val bIndex = keys.indexOfFirst { it.timeUs > timeUs }
        val a = resolved(keys[bIndex-1]); val b = resolved(keys[bIndex])
        val u = (timeUs-a.timeUs).toFloat()/(b.timeUs-a.timeUs)
        val low = ease(a.easeStart, a.easing); val high = ease(a.easeEnd, a.easing)
        val p = if(a.easing == "hold") 0f else if(abs(high-low) < 1e-7f) u else
            (ease(a.easeStart+(a.easeEnd-a.easeStart)*u,a.easing)-low)/(high-low)
        fun mix(x: Float, y: Float) = x+(y-x)*p
        fun optional(x: Float?,y: Float?)=if(x==null && y==null) null else mix(x ?:y!!,y ?:x!!)
        return MotionKey(timeUs,mix(a.scale,b.scale),mix(a.x,b.x),mix(a.y,b.y),mix(a.rotation,b.rotation),a.easing,
            opacity=mix(a.opacity,b.opacity),blur=mix(a.blur,b.blur),maskX=optional(a.maskX,b.maskX),maskY=optional(a.maskY,b.maskY))
    }
    // Preserve the original easing subinterval when trimming or splitting.
    fun crop(keys: List<MotionKey>, from: Long, to: Long,mask: Mask?=null): List<MotionKey> {
        if(keys.isEmpty()) return keys
        // Partition Back curves at extrema. Otherwise a cropped interval whose
        // endpoints happen to match would erase the overshoot between them.
        val turns=keys.zipWithNext().flatMap {(a,b) ->
            val c=1.70158f;val ci=c*1.525f
            val phases=when(a.easing) {"back_in" ->listOf(2*c/(3*(c+1)));"back_out" ->listOf(1-2*c/(3*(c+1)))
                "back_in_out" ->listOf(ci/(3*(ci+1)),1-ci/(3*(ci+1)));else ->emptyList()}
            phases.mapNotNull {phase ->
                val u=(phase-a.easeStart)/(a.easeEnd-a.easeStart)
                if(u>0 && u<1) a.timeUs+((b.timeUs-a.timeUs)*u.toDouble()).roundToLong() else null
            }.filter {it>from && it<to}
        }
        val times = (listOf(from,to) + keys.map { it.timeUs }.filter { it > from && it < to }+turns).distinct().sorted()
        return times.mapIndexed { i,t ->
            val posed=at(keys,t,mask)
            val pose=posed.copy(maskX=if(keys.any {it.maskX!=null}) posed.maskX else null,maskY=if(keys.any {it.maskY!=null}) posed.maskY else null)
            val aIndex = keys.indexOfLast { it.timeUs <= t }
            val a = keys.getOrNull(aIndex)
            val b = keys.getOrNull(aIndex+1)
            if(a != null && b != null && i < times.lastIndex) {
                val span=(b.timeUs-a.timeUs).toFloat()
                val low = ((t-a.timeUs)/span).coerceIn(0f,1f)
                val high = ((times[i+1]-a.timeUs)/span).coerceIn(0f,1f)
                pose.copy(timeUs=t-from,easing=a.easing,
                    easeStart=a.easeStart+(a.easeEnd-a.easeStart)*low,
                    easeEnd=a.easeStart+(a.easeEnd-a.easeStart)*high)
            } else pose.copy(timeUs=t-from,easing="linear",easeStart=0f,easeEnd=1f)
        }
    }
}

object MotionPresets {
    fun fade(keys: List<MotionKey>,duration: Long,mask: Mask?=null): List<MotionKey> {
        val span=minOf(300_000L,duration/3).coerceAtLeast(1)
        val base=Motion.crop(keys,0,duration,mask)
        val times=(base.map {it.timeUs}+listOf(0L,span,duration-span,duration)).distinct().sorted()
        return times.mapIndexed {i,time ->
            val pose=if(base.isNotEmpty() && i<times.lastIndex) Motion.crop(base,time,times[i+1]).first() else Motion.at(base,time)
            pose.copy(timeUs=time,opacity=when {time<span ->time.toFloat()/span;time>duration-span ->(duration-time).toFloat()/span;else ->1f})
        }
    }
}
data class AnimatedPose(val alpha: Float=1f, val scale: Float=1f, val x: Float=0f, val y: Float=0f, val rotation: Float=0f)
fun animationPose(a: Animation, time: Long, duration: Long, exit: Boolean=false): AnimatedPose {
    if(a.preset=="none") return AnimatedPose()
    val d=min(a.durationUs,duration/2).coerceAtLeast(1)
    val p=Motion.ease(((if(exit) duration-time else time).toFloat()/d).coerceIn(0f,1f),"ease_out")
    if(p>=1f) return AnimatedPose()
    val r=1-p
    return when(a.preset) {
        "fade" -> AnimatedPose(alpha=p)
        "slide_left" -> AnimatedPose(alpha=p,x=r*2)
        "slide_right" -> AnimatedPose(alpha=p,x=-r*2)
        "slide_up" -> AnimatedPose(alpha=p,y=-r*2)
        "slide_down" -> AnimatedPose(alpha=p,y=r*2)
        "pop" -> AnimatedPose(alpha=p,scale=.15f+.85f*p)
        "bounce" -> AnimatedPose(alpha=p,scale=max(.1f,p+.18f*sin(3*PI.toFloat()*p)*(1-p)))
        "slam" ->AnimatedPose(scale=1+2*r,x=sin(p*PI.toFloat()*16)*.045f*r,y=sin(p*PI.toFloat()*22)*.025f*r)
        "zoom_in" -> AnimatedPose(alpha=p,scale=1+(if(exit) .35f else -.35f)*r)
        "zoom_out" -> AnimatedPose(alpha=p,scale=1+(if(exit) -.35f else .35f)*r)
        "spin_left", "spin_right" -> AnimatedPose(alpha=p,scale=.35f+.65f*p,rotation=(if(a.preset=="spin_left") -180 else 180)*r)
        else -> AnimatedPose()
    }
}
object Edits {
    fun clampLayers(p: Project): Project = p.copy(
        titles=p.titles.mapNotNull { if(it.startUs>=p.durationUs) null else it.copy(endUs=min(it.endUs,p.durationUs)) },
        music=p.music.mapNotNull { if(it.startUs>=p.durationUs) null else it.copy(endUs=min(it.endUs,p.durationUs)) },
        images=p.images.mapNotNull {if(it.startUs>=p.durationUs) null else if(it.endUs<=p.durationUs) it else
            it.copy(endUs=p.durationUs,sourceOutUs=null,keys=Motion.crop(it.keys,0,p.durationUs-it.startUs,it.mask),
                pointEffects=PointEffects.crop(it.pointEffects,0,p.durationUs-it.startUs),exit=Animation())})
    fun trim(p: Project, id: String, from: Long, to: Long): Project = clampLayers(p.copy(clips=p.clips.map { c ->
        if(c.id!=id) c else {
            require(from>=0 && to-from>=MIN_CLIP) { "Keep at least 0.05 seconds of source media" }
            val start=((from-c.inUs)/c.speed.toDouble()).roundToLong()
            // Round the new span once. Subtracting two independently rounded
            // offsets can leave the last key one microsecond past the clip.
            val end=start+((to-from)/c.speed.toDouble()).roundToLong()
            c.copy(inUs=from,outUs=to,keys=Motion.crop(c.keys,start,end,c.mask),pointEffects=PointEffects.crop(c.pointEffects,start,end),effects=VideoLooks.shifted(c.effects,start),
                entrance=if(from==c.inUs) c.entrance else Animation(),exit=if(to==c.outUs) c.exit else Animation())
        }
    }))
    fun split(p: Project,id: String, absolute: Long): Project {
        val place=p.placements().first { it.clip.id==id }; val c=place.clip
        val local=absolute-place.startUs
        val source=c.inUs+(local*c.speed.toDouble()).roundToLong()
        require(source-c.inUs>=MIN_CLIP && c.outUs-source>=MIN_CLIP) { "Move the playhead inside the selected clip (at least 0.05s from each edge)" }
        val a=c.copy(outUs=source,keys=Motion.crop(c.keys,0,local,c.mask),pointEffects=PointEffects.crop(c.pointEffects,0,local),exit=Animation(),transition=ClipTransition())
        val b=c.copy(id=newId(),inUs=source,keys=Motion.crop(c.keys,local,c.durationUs,c.mask),pointEffects=PointEffects.crop(c.pointEffects,local,c.durationUs),entrance=Animation(),effects=VideoLooks.shifted(c.effects,local))
        return p.copy(clips=p.clips.flatMap { if(it.id==id) listOf(a,b) else listOf(it) })
    }
    fun speed(p: Project,id: String,speed: Float): Project = clampLayers(p.copy(clips=p.clips.map {
        if(it.id!=id) it else it.copy(speed=speed,keys=it.keys.map { k -> k.copy(timeUs=(k.timeUs*it.speed/speed).roundToLong()) },pointEffects=PointEffects.retime(it.pointEffects,it.speed/speed.toDouble()))
    }))
    fun delete(p: Project,id: String): Project = ClipTransitions.prune(clampLayers(p.copy(clips=p.clips.filterNot { it.id==id },titles=p.titles.filterNot { it.id==id },music=p.music.filterNot { it.id==id },images=p.images.filterNot {it.id==id})))
    /** Mute state of the clip, video overlay or audio layer [id]; null when that item has no sound to mute. */
    fun muted(p: Project,sources: Map<String,Source>,id: String?): Boolean? {
        if(id==null) return null
        fun audible(sourceId: String)=sources[sourceId]?.let {!it.image && it.hasAudio}==true
        p.clips.firstOrNull {it.id==id}?.let {return if(it.background==null && audible(it.sourceId)) it.muted else null}
        p.images.firstOrNull {it.id==id}?.let {return if(audible(it.sourceId)) it.muted else null}
        p.music.firstOrNull {it.id==id}?.let {return it.muted}
        return null
    }
    /** Mutes or unmutes one item's own sound; volume is kept so unmuting restores the previous level. */
    fun setMuted(p: Project,id: String,muted: Boolean): Project = p.copy(
        clips=p.clips.map {if(it.id==id) it.copy(muted=muted) else it},
        images=p.images.map {if(it.id==id) it.copy(muted=muted) else it},
        music=p.music.map {if(it.id==id) it.copy(muted=muted) else it})
    fun reorder(p: Project,id: String,direction: Int): Project {
        val clips=p.clips.toMutableList(); val i=clips.indexOfFirst { it.id==id }; val j=i+direction
        if(i>=0 && j in clips.indices) { val c=clips.removeAt(i); clips.add(j,c) }
        return ClipTransitions.prune(p.copy(clips=clips))
    }
}
