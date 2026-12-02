package com.cutagent.editor.model

/** Share textures across nonoverlapping text, preserving saved z-order. Media3's overlay shader takes at
 * most 15 overlays, so text is packed into the fewest batches: each title joins the lowest batch above
 * every earlier (lower) title it overlaps in time. Overlapping titles keep their order; titles that never
 * meet share a batch, so the batch count is the peak number of overlapping titles rather than the number
 * of breaks in the saved list. UI lanes may sort by time; renderer batches keep overlapping titles in order. */
object TitleTracks {
    fun batches(titles: List<Title>): List<List<Title>> {
        val result=mutableListOf<MutableList<Title>>()
        val batchOf=IntArray(titles.size)
        titles.forEachIndexed {i,title ->
            var batch=0
            for(j in 0 until i) {
                val below=titles[j]
                if(below.startUs<title.endUs && title.startUs<below.endUs) batch=maxOf(batch,batchOf[j]+1)
            }
            while(result.size<=batch) result.add(mutableListOf())
            result[batch].add(title)
            batchOf[i]=batch
        }
        return result
    }
    fun signature(titles: List<Title>)=batches(titles).map {batch ->batch.map {it.id}}
}
