package com.cutagent.editor.model

import kotlinx.serialization.Serializable
import java.util.Locale

/** UI and future retrieval consume the same versioned, offline source of truth. */
@Serializable data class GuideCatalog(val schemaVersion: Int,val contentVersion: Int,val appVersion: String,
    val locale: String,val articles: List<GuideArticle>)
@Serializable data class GuideArticle(val id: String,val category: String,val title: String,val summary: String,
    val location: String,val prerequisites: List<String>,val steps: List<String>,val tips: List<String>,
    val keywords: List<String>,val related: List<String>,val status: String="available") {
    fun matches(query: String): Boolean {
        val text=(listOf(title,category,summary,location)+prerequisites+steps+tips+keywords).joinToString(" ").lowercase(Locale.ROOT)
        return query.lowercase(Locale.ROOT).split(Regex("\\s+")).filter {it.isNotBlank()}.all {it in text}
    }
}
@Serializable data class SoundCatalog(val schemaVersion: Int,val packVersion: Int,val license: String,val sounds: List<SoundEffect>)
@Serializable data class SoundEffect(val id: String,val name: String,val description: String,val asset: String,
    val durationUs: Long,val sha256: String,val defaultVolume: Float=.7f)

object SoundEffects {
    /** Short cues start at the playhead, never shift backwards to fit the whole source. */
    fun layer(source: Source,totalUs: Long,playheadUs: Long,volume: Float): Music {
        require(totalUs>0) {"Add a clip or background before sound effects"}
        require(source.hasAudio && source.durationUs>0)
        require(volume in 0f..2f)
        // At the exact end, place the cue immediately before it so insertion stays useful.
        val latestStart=totalUs-minOf(MIN_CLIP,source.durationUs,totalUs)
        val start=if(playheadUs>=totalUs) (totalUs-source.durationUs).coerceAtLeast(0) else playheadUs.coerceIn(0,latestStart)
        return Music(sourceId=source.id,startUs=start,endUs=start+minOf(source.durationUs,totalUs-start),volume=volume)
    }
}
