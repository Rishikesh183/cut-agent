package com.cutagent.editor.model

import kotlin.math.*

/** Cross-track moves replace a time range, never ripple captions/audio or duplicate sound. */
object LayerTransfer {
    private fun fixedCanvas(p: Project,sources: Map<String,Source>): Project {
        if(p.output.ratio!="original") return p
        val size=CanvasSize.resolve(p,sources)
        return p.copy(output=p.output.copy(ratio="custom",width=size.width,height=size.height))
    }
    fun toOverlay(project: Project,id: String,sources: Map<String,Source>,targetUs: Long?=null): Project {
        val p=fixedCanvas(project,sources)
        val place=p.placements().first {it.clip.id==id};val c=place.clip
        require(c.background==null) {"Backgrounds stay on the main track. Choose an imported video or photo."}
        require(c.durationUs>=MIN_CLIP) {"Keep at least 0.05 seconds to move this clip to Overlay"}
        val source=sources.getValue(c.sourceId);val canvas=CanvasSize.resolve(p,sources)
        val fit=CanvasGeometry.fit(source.displayWidth,source.displayHeight,canvas,c.geometry,p.output.cover,c.effects.rotation)
        val width=fit.width*c.geometry.scale
        require(width in .01f..16f) {"Reduce this clip's zoom before moving it to Overlay"}
        val start=(targetUs ?:place.startUs).coerceIn(0,p.durationUs-c.durationUs)
        val layer=ImageLayer(id=c.id,sourceId=c.sourceId,startUs=start,endUs=start+c.durationUs,inUs=c.inUs,speed=c.speed,sourceOutUs=c.outUs,
            x=c.geometry.x,y=c.geometry.y,width=width,rotation=c.effects.rotation,crop=c.geometry.crop,
            opacity=c.opacity,volume=c.volume,muted=c.muted,effects=c.effects,mask=c.mask,maskCanvas=!c.maskLocal,
            stretchX=c.stretchX,stretchY=c.stretchY,cutout=c.cutout,keys=c.keys,entrance=c.entrance,exit=c.exit,pointEffects=c.pointEffects,frame=c.frame)
        val slot=Clip(outUs=c.durationUs,background=Background(color=p.output.background),muted=true)
        return ClipTransitions.prune(p.copy(clips=p.clips.map {if(it.id==id) slot else it},images=p.images+layer))
    }
    private fun fragment(c: Clip,from: Long,to: Long): Clip {
        if(from==0L && to==c.durationUs) return c
        val a=c.inUs+(from*c.speed).roundToLong();val b=if(to==c.durationUs) c.outUs else c.inUs+(to*c.speed).roundToLong()
        return c.copy(id=newId(),inUs=a,outUs=b,keys=Motion.crop(c.keys,from,to,c.mask),
            effects=VideoLooks.shifted(c.effects,from),pointEffects=PointEffects.crop(c.pointEffects,from,to),
            entrance=if(from==0L) c.entrance else Animation(),exit=if(to==c.durationUs) c.exit else Animation(),
            transition=if(to==c.durationUs) c.transition else ClipTransition())
    }
    fun toMain(project: Project,id: String,sources: Map<String,Source>,targetUs: Long?=null): Project {
        val p=fixedCanvas(project,sources);val layer=p.images.first {it.id==id}
        val span=layer.endUs-layer.startUs;val places=p.placements()
        val desired=(targetUs ?:layer.startUs).coerceIn(0,p.durationUs-span)
        fun validEdge(t: Long,start: Boolean): Boolean {
            val place=places.firstOrNull {t>it.startUs && t<it.endUs} ?:return true
            val remaining=if(start) t-place.startUs else place.endUs-t
            return (remaining*place.clip.speed).roundToLong()>=MIN_CLIP
        }
        // Snap a near-edge drop rather than creating unrenderable tiny clip fragments.
        val candidates=(listOf(desired,0L,p.durationUs-span)+places.flatMap {listOf(it.startUs,it.endUs,it.startUs-span,it.endUs-span)})
            .filter {it in 0..p.durationUs-span}.distinct().sortedBy {abs(it-desired)}
        val start=requireNotNull(candidates.firstOrNull {validEdge(it,true) && validEdge(it+span,false)}) {"This layer cannot fit between the clip boundaries. Shorten it or choose another position."}
        val end=start+span;val source=sources.getValue(layer.sourceId);val canvas=CanvasSize.resolve(p,sources)
        val geometry=ClipGeometry(x=layer.x,y=layer.y,crop=layer.crop,fitCrop=true)
        val fit=CanvasGeometry.fit(source.displayWidth,source.displayHeight,canvas,geometry,p.output.cover,layer.rotation)
        val factor=layer.width/fit.width;val scale=factor.coerceIn(.1f,4f)
        val sx=layer.stretchX*factor/scale;val sy=layer.stretchY*factor/scale
        require(sx in .1f..8f && sy in .1f..8f) {"Reduce the overlay's size/stretch before moving it to Video"}
        val clip=layer.asClip().copy(geometry=geometry.copy(scale=scale),volume=layer.volume,muted=layer.muted,
            cutout=layer.cutout,mask=layer.mask,maskLocal=!layer.maskCanvas,stretchX=sx,stretchY=sy,frame=layer.frame)
        var inserted=false
        val clips=buildList {
            for(place in places) {
                if(place.endUs<=start || place.startUs>=end) {add(place.clip);continue}
                if(place.startUs<start) add(fragment(place.clip,0,start-place.startUs))
                if(!inserted) {add(clip);inserted=true}
                if(place.endUs>end) add(fragment(place.clip,end-place.startUs,place.clip.durationUs))
            }
        }
        return ClipTransitions.prune(p.copy(clips=clips,images=p.images.filterNot {it.id==id}))
    }
}
