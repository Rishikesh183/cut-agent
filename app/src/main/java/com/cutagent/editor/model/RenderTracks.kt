package com.cutagent.editor.model

/** Packs overlay layers into as few render tracks as possible. Media3 keeps one video stream per
 * track alive for the whole edit, so thirty one-layer tracks stutter on a phone even when only two
 * layers are on screen at once. Input is top-first stacking order. Each layer goes to the track just
 * below every higher layer it overlaps in time, so overlapping layers keep their stacking and layers
 * that never meet share a track. Returns tracks top-first, each sorted by start time. */
object RenderTracks {
    /** Bottom-first stills that can move above the whole stack in preview: nothing that stays in the stack ever covers them. */
    fun liftable(bottomFirst: List<ImageLayer>,eligible: (ImageLayer)->Boolean): List<ImageLayer> {
        val heavy=BooleanArray(bottomFirst.size) {!eligible(bottomFirst[it])}
        return bottomFirst.filterIndexed {i,layer ->
            !heavy[i] && (i+1 until bottomFirst.size).none {j -> heavy[j] && bottomFirst[j].startUs<layer.endUs && layer.startUs<bottomFirst[j].endUs}
        }
    }
    fun pack(topFirst: List<ImageLayer>): List<List<ImageLayer>> {
        val lanes=mutableListOf<MutableList<ImageLayer>>()
        val laneOf=IntArray(topFirst.size)
        topFirst.forEachIndexed {i,layer ->
            var lane=0
            for(j in 0 until i) {
                val above=topFirst[j]
                if(above.startUs<layer.endUs && layer.startUs<above.endUs) lane=maxOf(lane,laneOf[j]+1)
            }
            while(lanes.size<=lane) lanes.add(mutableListOf())
            lanes[lane]+=layer
            laneOf[i]=lane
        }
        return lanes.map {lane ->lane.sortedBy {it.startUs}}
    }
}
