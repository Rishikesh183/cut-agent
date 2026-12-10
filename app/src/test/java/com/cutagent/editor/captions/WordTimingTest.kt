package com.cutagent.editor.captions

import com.cutagent.editor.model.*
import org.junit.Assert.*
import org.junit.Test

class WordTimingTest {
    private fun ms(value: Long)=value*1000
    private fun word(text: String,from: Long,to: Long)=CaptionCue(ms(from),ms(to),text)

    @Test fun `English words spoken as-is take their exact timestamps and translated words fill the speech between`() {
        val phrase=CaptionCue(0,ms(4000),"Virat hit a huge six")
        val spoken=listOf(word("Virat,",500,900),word("కొట్టాడు",1000,1600),word("పెద్ద",2000,2300),word("six!",3000,3400))
        val starts=WordTiming.align(listOf(phrase),spoken).single().words
        assertEquals(5,starts.size)
        assertEquals(ms(500),starts[0]);assertEquals(ms(3000),starts[4])
        // hit / a / huge share the 0.9 s of speech between the anchors, never the silence after 2.3 s.
        assertEquals(ms(1000),starts[1])
        assertTrue(starts.subList(1,4).all {it in ms(1000) until ms(2300)})
        assertEquals(starts.sorted(),starts)
    }
    @Test fun `translated words skip pauses in the speech`() {
        val phrase=CaptionCue(0,ms(3000),"We won the match today")
        val spoken=listOf(word("మనం",0,250),word("గెలిచాం",250,500),word("ఈ",2000,2200),word("మ్యాచ్",2200,2500))
        val starts=WordTiming.align(listOf(phrase),spoken).single().words
        assertTrue("no word starts in the silent 0.5-2.0 s gap: $starts",starts.none {it>ms(500) && it<ms(2000)})
        assertEquals(0L,starts.first());assertTrue(starts.last()>=ms(2000))
    }
    @Test fun `phrases without transcribed speech keep estimated timing`() {
        val phrase=CaptionCue(0,ms(2000),"No speech here")
        assertEquals(emptyList<Long>(),WordTiming.align(listOf(phrase),listOf(word("later",5000,5400))).single().words)
    }
    @Test fun `common words far from their position are not used as anchors`() {
        val phrase=CaptionCue(0,ms(4000),"the ball went over the rope")
        // "the" is only spoken at the very end; matching the first caption word to it would freeze the highlight.
        val spoken=listOf(word("బంతి",0,400),word("బౌండరీ",500,1200),word("దాటింది",1300,2000),word("the",3600,3800))
        val starts=WordTiming.align(listOf(phrase),spoken).single().words
        assertTrue(starts.first()<ms(1000))
    }
    @Test fun `short caption groups end where the next group's first word is spoken`() {
        val text="one two three four five six"
        val words=listOf(0L,ms(300),ms(600),ms(2500),ms(2800),ms(3100))
        val groups=Captioning.shortCues(listOf(CaptionCue(0,ms(4000),text,words)))
        assertEquals(listOf("one two three","four five six"),groups.map {it.text})
        assertEquals(ms(2500),groups[0].endUs);assertEquals(ms(2500),groups[1].startUs)
        assertEquals(listOf(0L,ms(300),ms(600)),groups[0].words);assertEquals(listOf(ms(2500),ms(2800),ms(3100)),groups[1].words)
    }
    @Test fun `titles carry relative word starts and the spoken word follows them`() {
        val cue=CaptionCue(ms(1000),ms(3000),"big win today",listOf(ms(1000),ms(1200),ms(2600)))
        val title=Captioning.titles(listOf(cue),"bold_pop").single()
        assertEquals(listOf(0L,ms(200),ms(1600)),title.wordStartsUs)
        val words=CaptionWords.words(title.text)
        assertEquals(1,CaptionWords.active(title,ms(2500),words))   // a letter-count estimate would already be on "today"
        assertEquals(2,CaptionWords.active(title,ms(2600),words))
        // Editing the words invalidates the timing and falls back to the estimate.
        val edited=title.copy(text="big win")
        assertEquals(1,CaptionWords.active(edited,ms(2500),CaptionWords.words(edited.text)))
        Validator.validate(Project(clips=listOf(Clip(outUs=ms(4000),background=Background())),titles=listOf(title)),emptyMap())
    }
    @Test fun `normalize drops word starts that no longer describe the text`() {
        val kept=Captioning.normalize(listOf(CaptionCue(0,ms(1000),"two  words",listOf(0L,ms(400)))),ms(5000)).single()
        assertEquals(listOf(0L,ms(400)),kept.words)
        val dropped=Captioning.normalize(listOf(CaptionCue(0,ms(1000),"three words now",listOf(0L,ms(400)))),ms(5000)).single()
        assertTrue(dropped.words.isEmpty())
    }
    @Test fun `trimming a caption keeps its words on the same moments of speech`() {
        val title=Title(text="big win today",startUs=ms(1000),endUs=ms(3000),wordStartsUs=listOf(0L,ms(200),ms(1600)),wordStyle=CaptionWordStyle(pattern="karaoke"))
        val trimmed=Layers.trim(Project(clips=listOf(Clip(outUs=ms(4000),background=Background())),titles=listOf(title)),title.id,ms(1100),ms(3000)).titles.single()
        assertEquals(listOf(0L,ms(100),ms(1500)),trimmed.wordStartsUs)
        assertEquals(2,CaptionWords.active(trimmed,ms(2600),CaptionWords.words(trimmed.text)))
    }
    @Test(expected=IllegalArgumentException::class) fun `reject word starts out of order`() {
        val title=Title(text="a b",endUs=SECOND,wordStartsUs=listOf(ms(500),ms(100)))
        Validator.validate(Project(clips=listOf(Clip(outUs=SECOND,background=Background())),titles=listOf(title)),emptyMap())
    }
}
