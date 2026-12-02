package com.cutagent.editor.model

data class LayerEndOption(val label: String,val requestedUs: Long,val endUs: Long) {val sourceLimited get()=endUs<requestedUs}
object LayerEnds {
    fun options(p: Project,id: String,sources: Map<String,Source>): List<LayerEndOption> {
        val layer=Layers.items(p,sources).first {it.id==id}
        val clipEnd=p.placements().firstOrNull {layer.startUs>=it.startUs && layer.startUs<it.endUs}?.endUs ?: p.durationUs
        val audio=p.music.firstOrNull {it.id==id}
        val video=p.images.firstOrNull {it.id==id && sources[it.sourceId]?.image==false}
        val sourceId=audio?.sourceId ?: video?.sourceId
        val sourceIn=audio?.inUs ?: video?.inUs ?: 0
        val limit=if(sourceId==null) p.durationUs else minOf(p.durationUs,layer.startUs+((sources.getValue(sourceId).durationUs-sourceIn)/(video?.speed ?:1f).toDouble()).toLong())
        return listOf("Clip end" to clipEnd,"Video end" to p.durationUs).map {(label,target) ->
            LayerEndOption(label,target,minOf(target,limit))
        }
    }
    fun apply(p: Project,id: String,option: LayerEndOption,sources: Map<String,Source>): Project {
        val layer=Layers.items(p,sources).first {it.id==id}
        require(option in options(p,id,sources)) {"Layer timing changed. Open its end menu again."}
        return Layers.trim(p,id,layer.startUs,option.endUs)
    }
}
