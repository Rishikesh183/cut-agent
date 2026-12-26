package com.cutagent.editor.motion

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import kotlin.coroutines.coroutineContext

class MotionHttpException(val code: Int,detail: String): Exception(when(code) {
    401 ->"The motion server rejected the token. Check AI graphics settings."
    403,429 ->detail.ifBlank {"The motion server does not allow this"}
    404 ->detail.ifBlank {"Not found on the motion server"}
    409 ->detail.ifBlank {"The server is still working on this job"}
    else ->"Motion server request failed (HTTP $code). ${detail.take(300)}"
})

/** Talks to the PC server. Large media is streamed, never held in memory. */
class MotionClient(config: MotionConfig) {
    private val base=MotionConfig.base(config.serverUrl)
    private val token=config.token

    private class Part(val name: String,val filename: String?=null,val mime: String="text/plain; charset=utf-8",
        val bytes: ByteArray?=null,val file: File?=null,val stream: (()->InputStream)?=null)

    private suspend fun call(method: String,path: String,contentType: String?=null,write: (suspend (OutputStream)->Unit)?=null,
        timeoutMs: Int=60_000): String=withContext(Dispatchers.IO) {
        val connection=URL(base+path).openConnection() as HttpURLConnection
        try {
            connection.requestMethod=method
            connection.connectTimeout=20_000;connection.readTimeout=timeoutMs;connection.instanceFollowRedirects=false
            connection.setRequestProperty("Authorization","Bearer $token")
            connection.setRequestProperty("Accept","application/json")
            if(write!=null) {
                connection.doOutput=true;connection.setChunkedStreamingMode(256*1024)
                contentType?.let {connection.setRequestProperty("Content-Type",it)}
                connection.outputStream.use {write(it)}
            }
            val code=connection.responseCode
            val body=(if(code in 200..299) connection.inputStream else connection.errorStream)?.use {readLimited(it)}.orEmpty()
            if(code !in 200..299) throw MotionHttpException(code,detail(body))
            body
        } finally {connection.disconnect()}
    }

    private fun readLimited(input: InputStream): String {
        val bytes=ByteArrayOutputStream();val buffer=ByteArray(8192)
        while(true) {
            val n=input.read(buffer);if(n<0) break
            require(bytes.size()+n<=8*1024*1024) {"Motion server response is too large"}
            bytes.write(buffer,0,n)
        }
        return bytes.toString("UTF-8")
    }

    private fun detail(body: String)=runCatching {
        (motionJson.parseToJsonElement(body) as JsonObject)["detail"]?.toString()?.trim('"')
    }.getOrNull().orEmpty()

    private suspend fun multipart(path: String,parts: List<Part>,timeoutMs: Int=600_000): String {
        val boundary="cutagent-"+UUID.randomUUID()
        return call("POST",path,"multipart/form-data; boundary=$boundary",{out ->
            for(part in parts) {
                val disposition="form-data; name=\"${part.name}\""+(part.filename?.let {"; filename=\"${it.replace("\"","")}\""} ?: "")
                out.write("--$boundary\r\nContent-Disposition: $disposition\r\nContent-Type: ${part.mime}\r\n\r\n".toByteArray())
                when {
                    part.bytes!=null ->out.write(part.bytes)
                    part.file!=null ->part.file.inputStream().use {copy(it,out)}
                    part.stream!=null ->part.stream.invoke().use {copy(it,out)}
                }
                out.write("\r\n".toByteArray())
            }
            out.write("--$boundary--\r\n".toByteArray())
        },timeoutMs)
    }

    private suspend fun copy(input: InputStream,out: OutputStream) {
        val buffer=ByteArray(256*1024)
        while(true) {coroutineContext.ensureActive();val n=input.read(buffer);if(n<0) break;out.write(buffer,0,n)}
    }

    private fun job(body: String)=motionJson.decodeFromString(MotionJob.serializer(),body)
    private fun enc(value: String)=URLEncoder.encode(value,"UTF-8").replace("+","%20")

    /** Checks the connection and returns the editor's name on this PC, or "" for the creator. */
    suspend fun health(): String=((motionJson.parseToJsonElement(call("GET","/health")) as JsonObject)["member"]?.jsonPrimitive?.content).orEmpty()

    suspend fun teamRequests(): List<TeamRequest> =motionJson.decodeFromString(ListSerializer(TeamRequest.serializer()),call("GET","/team/requests"))
    /** Starts exactly the request that was on screen; the PC refuses if the editor changed it since. */
    suspend fun approve(request: TeamRequest) {call("POST","/team/requests/${enc(request.id)}/approve","application/json",{
        it.write(buildJsonObject {put("at",request.at)}.toString().toByteArray())})}
    suspend fun decline(id: String) {call("POST","/team/requests/${enc(id)}/decline","application/json",{it.write("{}".toByteArray())})}

    suspend fun create(video: File,videoName: String,srt: ByteArray,script: String,ratios: List<String>,provider: String,tighten: Boolean=false,style: String="",mode: String="talking",pace: String="auto"): MotionJob=job(multipart("/jobs",listOf(
        Part("video",videoName,"video/mp4",file=video),
        Part("captions","captions.srt","application/x-subrip",bytes=srt),
        Part("script",bytes=script.toByteArray()),
        Part("ratios",bytes=ratios.joinToString(",").toByteArray()),
        Part("auto_plan",bytes="true".toByteArray()),
        Part("provider",bytes=provider.toByteArray()),
        Part("tighten",bytes=tighten.toString().toByteArray()),
        Part("style",bytes=style.toByteArray()),
        Part("pace",bytes=pace.toByteArray()),
        Part("mode",bytes=mode.toByteArray()),
    )))

    suspend fun get(id: String): MotionJob=job(call("GET","/jobs/${enc(id)}"))

    suspend fun replan(id: String,notes: String,provider: String,remember: Boolean=false,style: String?=null,pace: String?=null): MotionJob=job(call("POST","/jobs/${enc(id)}/plan","application/json",{
        it.write(buildJsonObject {
            put("notes",notes);put("provider",provider);put("remember",remember)
            if(style!=null) put("style",style)
            if(pace!=null) put("pace",pace)
        }.toString().toByteArray())
    }))

    /** The PC looks at the rendered edit and the photos; with [fix] it also revises + re-renders once. */
    suspend fun review(id: String,fix: Boolean): MotionJob=job(call("POST","/jobs/${enc(id)}/review","application/json",{
        it.write(buildJsonObject {put("fix",fix)}.toString().toByteArray())
    }))

    suspend fun styles()=StyleCatalog.parse(call("GET","/styles?details=true"))

    suspend fun patchScene(id: String,sceneId: String,patch: JsonObject): MotionJob=
        // HttpURLConnection has no PATCH; the server accepts POST on the same route.
        job(call("POST","/jobs/${enc(id)}/scenes/${enc(sceneId)}","application/json",{it.write(patch.toString().toByteArray())}))

    suspend fun uploadPhoto(id: String,slot: String,name: String,mime: String,open: ()->InputStream): MotionJob=
        job(multipart("/jobs/${enc(id)}/assets/${enc(slot)}",listOf(Part("photo",name,mime,stream=open)),120_000))

    suspend fun render(id: String,visualReview: Boolean?=null): MotionJob {
        val option=visualReview?.let {"?visual_review=$it"}.orEmpty()
        return job(call("POST","/jobs/${enc(id)}/render$option"))
    }

    /** (Re)writes the YouTube/Instagram title, description and keywords on the PC; poll the job for the result. */
    suspend fun writeSeo(id: String,notes: String): MotionJob=job(call("POST","/jobs/${enc(id)}/seo","application/json",{
        it.write(buildJsonObject {put("notes",notes)}.toString().toByteArray())
    }))

    /** The upload copy as one plain-text file, every field under its heading. */
    suspend fun seoText(id: String): String=call("GET","/jobs/${enc(id)}/seo.txt")

    suspend fun planPhoto(story: String,fresh: Boolean=false,previews: List<ByteArray> =emptyList()): com.cutagent.editor.photo.PostContent=
        com.cutagent.editor.photo.photoJson.decodeFromString(com.cutagent.editor.photo.PostContent.serializer(),
            multipart("/photo/plan",buildList {
                add(Part("story",bytes=story.toByteArray()))
                add(Part("fresh",bytes=fresh.toString().toByteArray()))
                previews.forEachIndexed {i,bytes ->add(Part("previews","preview-$i.jpg","image/jpeg",bytes=bytes))}
            },180_000))

    suspend fun proof(spec: PressDesign,jobId: String?,picture: ByteArray?): ByteArray=withContext(Dispatchers.IO) {
        val body=multipart("/press/render",buildList {
            add(Part("design",bytes=spec.encode().toByteArray()))
            if(jobId!=null) add(Part("job_id",bytes=jobId.toByteArray()))
            if(picture!=null) {
                val png=picture.firstOrNull()==0x89.toByte()
                add(Part("photo",if(png) "photo.png" else "photo.jpg",if(png) "image/png" else "image/jpeg",bytes=picture))
            }
        },60_000)
        val encoded=(motionJson.parseToJsonElement(body) as JsonObject).getValue("jpeg").jsonPrimitive.content
        java.util.Base64.getDecoder().decode(encoded)
    }

    suspend fun thumbnail(id: String,ratio: String): ByteArray=withContext(Dispatchers.IO) {
        val orient=if(ratio=="9:16") "portrait" else "landscape"
        val c=URL("$base/jobs/${enc(id)}/thumbnail/$orient").openConnection() as HttpURLConnection
        try {
            c.connectTimeout=20_000;c.readTimeout=45_000;c.instanceFollowRedirects=false;c.useCaches=false
            c.setRequestProperty("Authorization","Bearer $token")
            val code=c.responseCode
            if(code !in 200..299) throw MotionHttpException(code,c.errorStream?.use {detail(readLimited(it))}.orEmpty())
            c.inputStream.use {input ->
                val out=ByteArrayOutputStream()
                val buffer=ByteArray(8192)
                while(true) {
                    val n=input.read(buffer)
                    if(n<0) break
                    require(out.size()+n<=6*1024*1024) {"Thumbnail is too large."}
                    out.write(buffer,0,n)
                }
                out.toByteArray()
            }
        } finally {c.disconnect()}
    }

    /** Streams the CutAgent bundle zip for one orientation ("portrait"/"landscape") into [dest]. */
    suspend fun download(id: String,orient: String,dest: File)=withContext(Dispatchers.IO) {
        val connection=URL("$base/jobs/${enc(id)}/export/${enc(orient)}").openConnection() as HttpURLConnection
        try {
            connection.connectTimeout=20_000;connection.readTimeout=120_000;connection.instanceFollowRedirects=false
            connection.setRequestProperty("Authorization","Bearer $token")
            val code=connection.responseCode
            if(code !in 200..299) throw MotionHttpException(code,connection.errorStream?.use {readLimited(it)}.orEmpty())
            val partial=File(dest.path+".partial")
            connection.inputStream.use {input -> partial.outputStream().use {copy(input,it)}}
            require(partial.renameTo(dest)) {"Could not save the downloaded bundle"}
        } finally {connection.disconnect()}
    }
}
