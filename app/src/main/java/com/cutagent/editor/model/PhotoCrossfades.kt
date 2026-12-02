package com.cutagent.editor.model

/** Fade a still of the outgoing main photo above the incoming main photo. Neither
 * timeline nor audio is retimed, and both colors contribute throughout the fade. */
object PhotoCrossfades {
    fun validate(p: Project,sources: Map<String,Source>) {
        p.clips.forEachIndexed {i,c ->if(c.transition.preset=="photo_crossfade") {
            val next=p.clips.getOrNull(i+1)
            require(c.background==null && next?.background==null && sources[c.sourceId]?.image==true && sources[next?.sourceId]?.image==true) {"Photo crossfade needs two adjacent photos"}
        }}
    }
    fun overlays(p: Project,sources: Map<String,Source>): List<ImageLayer> {
        val canvas=CanvasSize.resolve(p,sources)
        val occupied=(p.clips.map {it.id}+p.images.map {it.id}+p.titles.map {it.id}+p.music.map {it.id}).toMutableSet()
        return p.placements().mapIndexedNotNull {i,place ->
            val c=place.clip
            if(c.transition.preset!="photo_crossfade") return@mapIndexedNotNull null
            val source=sources.getValue(c.sourceId);val next=p.clips[i+1]
            val span=ClipTransitions.duration(c,next)
            val key=Motion.at(c.keys,c.durationUs,c.mask)
            val fit=CanvasGeometry.fit(source.displayWidth,source.displayHeight,canvas,c.geometry,p.output.cover,c.effects.rotation)
            var renderId="crossfade_${c.id}";while(renderId in occupied) renderId+="_"
            occupied.add(renderId)
            ImageLayer(id=renderId,sourceId=c.sourceId,startUs=place.endUs,endUs=place.endUs+span,
                x=(c.geometry.x+key.x-.5f),y=(c.geometry.y+key.y-.5f),width=fit.width*c.geometry.scale*key.scale.coerceAtLeast(.001f),
                opacity=c.opacity*key.opacity.coerceIn(0f,1f),rotation=c.effects.rotation+key.rotation,crop=c.geometry.crop,
                muted=true,volume=0f,cutout=c.cutout,stretchX=c.stretchX,stretchY=c.stretchY,
                effects=VideoLooks.shifted(c.effects,c.durationUs),mask=c.mask.copy(x=key.maskX ?:c.mask.x,y=key.maskY ?:c.mask.y),maskCanvas=!c.maskLocal,
                keys=listOf(MotionKey(0,opacity=1f,blur=key.blur),MotionKey(span,opacity=0f,blur=key.blur)),frame=c.frame)
        }
    }
}
