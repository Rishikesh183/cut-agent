package com.cutagent.editor.photo

import org.junit.Assert.*
import org.junit.Test

class EditorialTest {
    private val content=PostContent(tagLeft="IPL 2026 · Q1",tagRight="MI vs CSK",headline="The {GOAT.}",name="Jasprit Bumrah",
        hero="4/8",heroLabel="Best IPL figures",stats=listOf(PostStat("2.00","Economy"),PostStat("18","Dots")),
        balls=listOf("0","W","4","0","1","6"),footerLeft="4 – 1 – 8 – 1",footerRight="Overs · Maidens · Runs · Wickets",
        accent="#D4A017",base="#07121F",working="8/4 = 2.00")

    @Test fun buildsTheEditorialLayoutInsideTheCanvas() {
        val doc=Editorial.build(content,listOf(PhotoAsset("a.jpg",.4f,.3f)))
        assertEquals(1080,doc.width);assertEquals(1350,doc.height);assertEquals("#07121F",doc.background)
        val photo=doc.layers.first()
        assertTrue(photo.isImage);assertEquals("a.jpg",photo.src);assertEquals(.4f,photo.fx);assertEquals(1080f,photo.w)
        assertEquals("#07121F",photo.fadeColor)
        val hero=doc.layers.first {it.name=="Hero number"}
        assertEquals("4{/}8",hero.text);assertEquals("anton",hero.font);assertFalse(hero.accentItalic)
        val headline=doc.layers.first {it.name=="Headline"}
        assertEquals("dm_serif",headline.font);assertTrue(headline.y<hero.y)
        assertEquals(1,doc.layers.count {it.kind==PhotoLayer.ELLIPSE && it.fill=="#D4A017"})  // the wicket
        for(l in doc.layers) assertTrue("${l.label} at ${l.y}",l.y>=0f && l.y+l.h<=doc.height+1f)
        assertEquals("8/4 = 2.00",doc.note)
    }

    @Test fun severalPlayersGetPanelsTopPlayerWidest() {
        val doc=Editorial.build(content.copy(players=listOf("A","B","C")),listOf(PhotoAsset("a"),PhotoAsset("b"),PhotoAsset("c")))
        val panels=doc.layers.filter {it.isImage}
        assertEquals(3,panels.size)
        assertTrue(panels[0].w>panels[1].w && panels[1].w==panels[2].w)
        assertEquals(1080f,panels.last().x+panels.last().w,0.5f)
    }

    @Test fun emptyContentStillMakesAnEditablePost() {
        val doc=Editorial.build(PostContent(),emptyList(),1080,1080)
        assertEquals(1,doc.layers.size);assertEquals("",doc.layers[0].src)
        assertEquals(doc,PhotoDoc.decode(doc.encode()))
    }

    private fun tiles(vararg t: Pair<String,Int>)=t.flatMap {(league,count) ->(1..count).map {PostTile(league,"'%02d".format(it+9))}}
    private val cabinet=PostContent(tagLeft="T20 franchise cricket",tagRight="All leagues",headline="The {trophy} cabinet",
        dek="Most T20 titles won by a franchise group, counted across every league they own.",unit="titles",
        rows=listOf(PostRow("Mumbai Indians","IPL · CLT20 · WPL · MLC · ILT20 · SA20","13",tiles("IPL" to 5,"CLT20" to 2,"WPL" to 2,"MLC" to 2,"ILT20" to 1,"SA20" to 1),"#1E5BC6"),
            PostRow("Knight Riders","CPL · IPL · WCPL · MLC","10",tiles("CPL" to 5,"IPL" to 3,"WCPL" to 1,"MLC" to 1),"#4B2A8C"),
            PostRow("Chennai Super Kings","IPL · CLT20","7",tiles("IPL" to 5,"CLT20" to 2),"#F2C300"),
            PostRow("Sunrisers","SA20 · IPL","4",tiles("SA20" to 3,"IPL" to 1),"#E8651E")),
        footerLeft="Each tile = one title",footerRight="Updated Dec 2026",message="MI lead, 3 clear of KKR",working="5+2+2+2+1+1 = 13")

    @Test fun comparisonGetsOneRankedRowPerItemWithATilePerTitle() {
        val doc=Editorial.build(cabinet,listOf(PhotoAsset("logos.jpg")))
        assertTrue(doc.layers.filter {it.isImage}.all {it.hidden})  // no "X vs Y" picture behind a ranking
        assertTrue(doc.layers.none {it.name=="Hero number"})
        assertEquals(34,doc.layers.count {it.name.contains(" tile ")})
        val numbers=cabinet.rows.map {r ->doc.layers.first {it.name=="${r.name} number"}}
        assertEquals(listOf("13","10","7","4"),numbers.map {it.text})
        assertTrue(numbers.zipWithNext().all {(a,b) ->a.y<b.y})  // ranked top to bottom
        // Each row's tiles sit below its own number and above the next row's.
        val rowTops=numbers.map {it.y}+doc.height.toFloat()
        cabinet.rows.forEachIndexed {i,r ->
            for(t in doc.layers.filter {it.name.startsWith("${r.name} tile")}) assertTrue(t.y>rowTops[i] && t.y+t.h<rowTops[i+1])
        }
        // CSK yellow: outlined tile with yellow type, never dark text on a yellow plate.
        val csk=doc.layers.first {it.name=="Chennai Super Kings tile 1"}
        assertEquals("#F2C300",csk.stroke);assertEquals("#2EF2C300",csk.fill)
        val footer=doc.layers.filter {it.group=="footer"}.minOf {it.y}
        for(l in doc.layers.filterNot {it.isImage || it.group=="footer"}) assertTrue("${l.label} at ${l.y}",l.y>=0f && l.y+l.h<=footer)
        assertEquals("MI lead, 3 clear of KKR\n5+2+2+2+1+1 = 13",doc.note)
    }

    @Test fun measuresThatAreNotCountsGetBarsAsLongAsTheValue() {
        val doc=Editorial.build(PostContent(headline="Top {run} scorers",rows=listOf(PostRow("Kohli",value="741",color="#D11F2D"),
            PostRow("Gaikwad",value="583",color="#F2C300"))),emptyList())
        val bars=doc.layers.filter {it.name.endsWith(" bar")}
        assertEquals(2,bars.size);assertEquals(583f/741f,bars[1].w/bars[0].w,.01f)
    }
}
