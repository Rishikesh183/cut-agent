package com.cutagent.editor.motion

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.decodeFromJsonElement
import java.net.URI

/** Responses from the PC motion-graphics server (hyper-frames-test/server). Lenient: the server may add fields. */
val motionJson=Json { ignoreUnknownKeys=true; encodeDefaults=true; explicitNulls=false }

@Serializable data class MotionScene(val id: String,val start: Double,val end: Double,val mode: String,val template: String,
    val data: JsonObject=JsonObject(emptyMap()),@SerialName("needs_input") val needsInput: List<String> =emptyList(),
    val reason: String="",val approved: Boolean=true)
@Serializable data class MotionPlan(val scenes: List<MotionScene> =emptyList(),val theme: String="")
@Serializable data class MotionAsset(val slot: String,val description: String="",val file: String?=null,
    @SerialName("in_library") val inLibrary: Boolean=false,val ready: Boolean=false,val cutout: Boolean=false)
@Serializable data class MotionRender(@SerialName("scene_id") val sceneId: String,val ratio: String,val status: String,
    val detail: String="",val file: String?=null)
@Serializable data class MotionJob(val id: String,val status: String,val error: String="",val ratios: List<String> =emptyList(),
    val plan: MotionPlan?=null,val renders: List<MotionRender> =emptyList(),val exports: Map<String,String> =emptyMap(),
    val assets: List<MotionAsset> =emptyList(),@SerialName("missing_assets") val missingAssets: List<String> =emptyList(),
    val templates: List<String> =emptyList(),val provider: String="claude",val tightened: String="",
    val review: MotionReview?=null,val style: String="",val mode: String="talking",val limits: MotionLimits?=null,
    val seo: MotionSeo?=null,@SerialName("seo_writing") val seoWriting: Boolean=false,@SerialName("seo_error") val seoError: String="",
    val pace: String="auto",@SerialName("visual_review_available") val visualReviewAvailable: Boolean=false,
    val request: PendingRequest?=null,@SerialName("request_note") val requestNote: String="") {
    val voice: Boolean get()=mode=="voice"
    val busy: Boolean get()=status=="planning" || status=="rendering" || status=="reviewing"
}
/** AI work an editor asked for; it runs once the creator taps Start AI. */
@Serializable data class PendingRequest(val kind: String="plan",val by: String="",val at: String="")
@Serializable data class TeamRequest(val id: String,val by: String,val kind: String,val at: String,val notes: String="",
    @SerialName("duration_s") val durationS: Double=0.0,val mode: String="talking",val provider: String="claude",
    val script: String="",val captions: String="") {
    val label: String get()=requestLabel(kind)
}
fun requestLabel(kind: String)=when(kind) {
    "plan" ->"plan the graphics";"render" ->"make the video with AI";"review" ->"review and fix the edit"
    "seo" ->"write title and description";else ->kind
}
/** Upload copy the PC writes for the finished video: search keywords in the text, no tag lists or hashtags. */
@Serializable data class SeoYoutube(val title: String="",@SerialName("alt_titles") val altTitles: List<String> =emptyList(),
    val description: String="",val keywords: List<String> =emptyList())
@Serializable data class SeoInstagram(val caption: String="",val keywords: List<String> =emptyList(),
    @SerialName("alt_text") val altText: String="")
@Serializable data class MotionSeo(val youtube: SeoYoutube=SeoYoutube(),val instagram: SeoInstagram=SeoInstagram(),
    val thumbnail: PressDesign?=null,@SerialName("thumbnail_error") val thumbnailError: String="")

@Serializable data class PressDesign(
    val layout: String="news",val theme: String="gold",val ratio: String="4:5",
    val headline: String="",val accent: String="",val detail: String="",val credit: String="",
    val names: List<String> =emptyList(),val photo: String="",val why: String="",
    val x: Float=.5f,val y: Float=.32f,val zoom: Float=1f,val tone: String="natural",
    val hasPhoto: Boolean=false,val version: String="",val variant: String="classic"
) {
    val guidance: String get()=when(layout) {
        "breaking" -> "Use for a confirmed, time-sensitive event. Include the timing in the text when available."
        "statement" -> "Keep the wording neutral and name the speaker or organisation."
        "announcement" -> "Lead with the new role or decision. Include when it takes effect."
        "report" -> "The graphic marks this as unconfirmed. Keep the qualification and original source."
        "stat" -> "Put the number and its unit together in Key figure."
        "squad" -> if(names.isEmpty()) "Add one name per line for a team sheet, or keep the announcement without names." else ""
        else -> ""
    }
    fun issue(): String?=when {
        headline.isBlank() && accent.isBlank() -> "Add a headline or a highlight."
        layout=="quote" && (credit.isBlank() || detail.isBlank()) -> "Include the quote and its speaker."
        names.size>24 || names.any {it.length>65} -> "Use up to 24 names of 65 characters each."
        layout!="squad" && names.isNotEmpty() -> "Choose Squad or clear the player list."
        else -> null
    }
    fun encode()=motionJson.encodeToString(serializer(),this)
    companion object {
        val layouts=listOf("news","breaking","statement","announcement","report","quote","squad","stat","split")
    }
}
/** What this edit took out of the Claude plan limits, in percentage points, as Claude Code reports them. */
@Serializable data class MotionLimits(@SerialName("session_used") val sessionUsed: Double=0.0,@SerialName("week_used") val weekUsed: Double=0.0,
    @SerialName("session_now") val sessionNow: Double=0.0,@SerialName("week_now") val weekNow: Double=0.0,
    @SerialName("session_resets") val sessionResets: Long?=null)
@Serializable data class MotionIssue(@SerialName("scene_id") val sceneId: String="",val slot: String="",val problem: String="",val fix: String="")
/** The PC's self-review of the rendered edit: defects it saw in the frames and in the uploaded photos. */
@Serializable data class MotionReview(val summary: String="",@SerialName("edit_issues") val editIssues: List<MotionIssue> =emptyList(),
    @SerialName("photo_issues") val photoIssues: List<MotionIssue> =emptyList(),val round: Int=1,
    @SerialName("sample_count") val sampleCount: Int=0)

/** Planners the PC can run on the creator's own subscriptions: id to display name. */
val MotionPlanners=listOf("claude" to "Claude","codex" to "ChatGPT")
val TalkingStyles=listOf("half-screen","creator-graphics","quiz","daily-cricket")
@Serializable data class StyleCatalog(val styles: List<String> =emptyList(),val paces: List<String> =emptyList()) {
    companion object {
        fun parse(response: String): StyleCatalog {
            val data=motionJson.parseToJsonElement(response)
            // Older PCs return a bare list and have no separate pace control.
            // A running older process can see the new prompt files before its renderer has restarted.
            return if(data is JsonArray) StyleCatalog(motionJson.decodeFromJsonElement<List<String>>(data)
                .filterNot {it=="match-desk" || it=="long-read"})
            else motionJson.decodeFromJsonElement<StyleCatalog>(data)
        }
    }
}
fun plannerName(id: String)=MotionPlanners.firstOrNull {it.first==id}?.second ?: id

/** Bundle manifest written by the server exporter next to project.json/sources.json. */
@Serializable data class BundleMedia(val sourceId: String,val path: String,val sha256: String="",val bytes: Long=0)
@Serializable data class BundleManifest(val format: String,val version: Int,val jobId: String="",val ratio: String="",
    val project: String="project.json",val sources: String="sources.json",val media: List<BundleMedia> =emptyList(),
    val warnings: List<String> =emptyList(),
    /** Projects shared from a phone: their name, and the imported fonts they use (font id to name). */
    val name: String="",val fonts: Map<String,String> =emptyMap())

@Serializable data class MotionConfig(val serverUrl: String="",val token: String="",
    /** An editor's name on the creator's PC; empty on the creator's own phone. */
    val member: String="") {
    override fun toString()="MotionConfig(serverUrl=$serverUrl, member=$member, token=redacted)"
    val configured: Boolean get()=serverUrl.isNotBlank() && token.isNotBlank()
    fun validate() {
        if(serverUrl.isNotBlank()) base(serverUrl)
        require(token.length<=512) {"Server token is too long"}
    }
    companion object {
        /** HTTPS only (e.g. `tailscale serve` on the PC); the token never travels in clear text. */
        fun base(value: String): String {
            val uri=runCatching {URI(value.trim())}.getOrElse {error("Enter the server's HTTPS address")}
            require(uri.scheme=="https" && !uri.host.isNullOrBlank() && uri.userInfo==null && uri.query==null && uri.fragment==null) {
                "Use an HTTPS address without credentials, query parameters or fragments, e.g. https://my-pc.tailnet.ts.net"
            }
            return uri.toASCIIString().trimEnd('/')
        }
    }
}
