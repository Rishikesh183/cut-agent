package com.cutagent.editor.model

import java.text.BreakIterator
import java.util.Locale

/** UTF-16 endpoints of complete characters; never reveal half a surrogate/mark.
 * Renderers cache these per text instead of allocating an iterator every frame. */
object TextReveal {
    fun boundaries(text: String): IntArray {
        val iterator=BreakIterator.getCharacterInstance(Locale.ROOT)
        iterator.setText(text)
        return buildList {
            var end=iterator.next()
            while(end!=BreakIterator.DONE) {add(end);end=iterator.next()}
        }.toIntArray()
    }
    fun visibleEnd(title: Title,timeUs: Long,ends: IntArray): Int {
        if(title.entrance.preset !in listOf("typewriter","word_reveal")) return title.text.length
        if(timeUs<title.startUs || timeUs>=title.endUs || ends.isEmpty()) return 0
        val span=minOf(title.entrance.durationUs,(title.endUs-title.startUs)/2).coerceAtLeast(1)
        val progress=((timeUs-title.startUs).toDouble()/span).coerceIn(0.0,1.0)
        val index=((ends.size-1)*progress).toInt()
        return ends[index]
    }
}
