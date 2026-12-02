package com.cutagent.editor.model

const val DEFAULT_LAYER_DURATION=5*SECOND
data class LayerRange(val startUs: Long,val endUs: Long) {val durationUs get()=endUs-startUs}
enum class LayerKind(val label: String) {VIDEO("Video"),MOTION("Motion"),IMAGE("Overlay"),TEXT("Text"),AUDIO("Audio")}
data class LayerItem(val id: String,val kind: LayerKind,val label: String,val startUs: Long,val endUs: Long)
data class LayerRow(val key: String,val kind: LayerKind,val header: Boolean,
    val expanded: Boolean=true,val count: Int=0,val children: List<LayerItem> =emptyList(),val laneIndex: Int=0) {
    val height: Int get()=when {header -> 38;!expanded -> 32;kind==LayerKind.VIDEO -> 56;kind==LayerKind.MOTION -> 32;else -> 46}
}
object Layers {
    /** The overlay shows `source` instead, keeping everything the creator set: place, size, timing, keys, animations,
     * filters, mask, frame, shadow, opacity and background removal. A crop was cut for the old picture, so it resets. A
     * video keeps the overlay's length when it is long enough, otherwise the overlay ends with the video. */
    fun replaceSource(p: Project,layerId: String,source: Source): Project {
        require(source.image || source.mime.startsWith("video/")) {"Choose a photo or video for the overlay"}
        return p.copy(images=p.images.map {layer ->
            if(layer.id!=layerId) return@map layer
            val endUs=if(source.image) layer.endUs else minOf(layer.endUs,layer.startUs+(source.durationUs/layer.speed).toLong())
            layer.copy(sourceId=source.id,inUs=0,sourceOutUs=null,endUs=endUs.coerceAtLeast(layer.startUs+1_000),crop=SourceCrop())
        })
    }
    fun defaultRange(totalUs: Long,playheadUs: Long,sourceDurationUs: Long=Long.MAX_VALUE): LayerRange {
        require(totalUs>0 && sourceDurationUs>0) {"Add a video or photo to the main track first"}
        val duration=minOf(DEFAULT_LAYER_DURATION,totalUs,sourceDurationUs)
        val start=playheadUs.coerceIn(0,totalUs-duration)
        return LayerRange(start,start+duration)
    }
    fun items(p: Project,sources: Map<String,Source>): List<LayerItem> =
        p.images.mapIndexed {i,it ->LayerItem(it.id,LayerKind.IMAGE,sources[it.sourceId]?.name ?: "Overlay ${i+1}",it.startUs,it.endUs)}+
        p.titles.mapIndexed {i,it ->LayerItem(it.id,LayerKind.TEXT,it.displayText.ifBlank {"Text ${i+1}"},it.startUs,it.endUs)}+
        p.music.mapIndexed {i,it ->LayerItem(it.id,LayerKind.AUDIO,sources[it.sourceId]?.name ?: "Audio ${i+1}",it.startUs,it.endUs)}
    /** Interval partitioning: touching ends share a lane; only concurrent items need another.
     * This is a view of the timeline, never a change to saved stacking order or media routing. */
    fun lanes(items: List<LayerItem>): List<List<LayerItem>> {
        val lanes=mutableListOf<MutableList<LayerItem>>()
        items.withIndex().sortedWith(compareBy<IndexedValue<LayerItem>> {it.value.startUs}.thenBy {it.index}).forEach {(_,item) ->
            val lane=lanes.firstOrNull {it.last().endUs<=item.startUs}
            if(lane==null) lanes+=mutableListOf(item) else lane+=item
        }
        return lanes
    }
    fun rows(p: Project,sources: Map<String,Source>,collapsedGroups: Set<String>,collapsedTracks: Set<String>): List<LayerRow> {
        val items=items(p,sources)
        val motion=p.clips.any {it.keys.isNotEmpty() || it.pointEffects.isNotEmpty() || it.entrance.preset!="none" || it.exit.preset!="none"}
        return buildList {
            for(kind in LayerKind.entries) {
                val group=items.filter {it.kind==kind}
                if(kind==LayerKind.MOTION && !motion) continue
                val expanded=kind.name !in collapsedGroups
                val count=when(kind) {LayerKind.VIDEO ->p.clips.size;LayerKind.MOTION ->p.clips.sumOf {it.keys.size+(if(it.entrance.preset!="none") 1 else 0)+(if(it.exit.preset!="none") 1 else 0)};else ->group.size}
                add(LayerRow("group:${kind.name}",kind,true,expanded=expanded,count=count))
                if(expanded) {
                    if(kind==LayerKind.VIDEO || kind==LayerKind.MOTION) add(LayerRow("track:${kind.name}",kind,false))
                    else {
                        lanes(group).forEachIndexed {index,children ->
                            val key="lane:${kind.name}:$index"
                            add(LayerRow(key,kind,false,expanded=key !in collapsedTracks,count=children.size,children=children,laneIndex=index))
                        }
                    }
                }
            }
        }
    }
    fun shift(p: Project,id: String,deltaUs: Long): Project {
        val layer=items(p,emptyMap()).first {it.id==id}
        val delta=deltaUs.coerceIn(-layer.startUs,p.durationUs-layer.endUs)
        return p.copy(titles=p.titles.map {if(it.id==id) it.copy(startUs=it.startUs+delta,endUs=it.endUs+delta) else it},
            music=p.music.map {if(it.id==id) it.copy(startUs=it.startUs+delta,endUs=it.endUs+delta) else it},
            images=p.images.map {if(it.id==id) it.copy(startUs=it.startUs+delta,endUs=it.endUs+delta) else it})
    }
    fun trim(p: Project,id: String,startUs: Long,endUs: Long): Project =p.copy(
        titles=p.titles.map {if(it.id==id) it.copy(startUs=startUs,endUs=endUs) else it},
        images=p.images.map {if(it.id==id) {
            val delta=startUs-it.startUs
            it.copy(startUs=startUs,endUs=endUs,inUs=(it.inUs+kotlin.math.round(delta*it.speed.toDouble()).toLong()).coerceAtLeast(0),sourceOutUs=if(endUs==it.endUs) it.sourceOutUs else null,
                keys=Motion.crop(it.keys,delta,endUs-it.startUs,it.mask),pointEffects=PointEffects.crop(it.pointEffects,delta,endUs-it.startUs),effects=VideoLooks.shifted(it.effects,delta),
                entrance=if(delta==0L) it.entrance else Animation(),exit=if(endUs==it.endUs) it.exit else Animation())
        } else it},
        music=p.music.map {if(it.id==id) it.copy(startUs=startUs,endUs=endUs,inUs=it.inUs+startUs-it.startUs) else it})
    fun split(p: Project,id: String,timeUs: Long): Project {
        val layer=p.images.first {it.id==id}
        require(timeUs-layer.startUs>=MIN_CLIP && layer.endUs-timeUs>=MIN_CLIP) {"Move the playhead inside the overlay"}
        return p.copy(images=p.images.flatMap {if(it.id!=id) listOf(it) else listOf(
            it.copy(endUs=timeUs,sourceOutUs=if(it.sourceOutUs!=null) it.inUs+kotlin.math.round((timeUs-it.startUs)*it.speed.toDouble()).toLong() else null,keys=Motion.crop(it.keys,0,timeUs-it.startUs,it.mask),pointEffects=PointEffects.crop(it.pointEffects,0,timeUs-it.startUs),exit=Animation()),
            it.copy(id=newId(),startUs=timeUs,inUs=it.inUs+kotlin.math.round((timeUs-it.startUs)*it.speed.toDouble()).toLong(),
                keys=Motion.crop(it.keys,timeUs-it.startUs,it.endUs-it.startUs,it.mask),pointEffects=PointEffects.crop(it.pointEffects,timeUs-it.startUs,it.endUs-it.startUs),entrance=Animation(),
                effects=VideoLooks.shifted(it.effects,timeUs-it.startUs)))})
    }
}
