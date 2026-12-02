@file:Suppress("UnstableApiUsage")
package com.cutagent.editor.model

import com.cutagent.editor.data.EditorLibrary
import com.cutagent.editor.data.Store
import com.cutagent.editor.engine.PreviewPipeline
import com.cutagent.editor.engine.RenderPlan
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class])
class EditorLibraryTest {
    private val context get()=RuntimeEnvironment.getApplication()
    @Test fun `guide loads the shipped catalog with unique IDs valid cross references and searchable controls`()=runBlocking {
        val guide=EditorLibrary.guide(context)
        val ids=guide.articles.map {it.id}
        assertEquals(ids.size,ids.toSet().size)
        assertTrue(ids.containsAll(listOf("audio.sounds","crop.source","text.edit","saving.undo","timeline.ends")))
        guide.articles.forEach {
            assertTrue(it.id.matches(Regex("[a-z]+\\.[a-z-]+")))
            assertTrue(it.title.isNotBlank() && it.location.isNotBlank() && it.summary.isNotBlank())
            assertTrue(it.steps.isNotEmpty() && it.keywords.isNotEmpty())
            assertTrue(it.related.all {id ->id in ids})
            assertEquals("available",it.status)
        }
        assertEquals("audio.sounds",guide.articles.single {it.matches("WHOOSH whip")}.id)
        assertTrue(guide.articles.first {it.id=="crop.source"}.matches("crop handles"))
        assertTrue(guide.articles.all {it.matches("  ")})
        assertFalse(guide.articles.any {it.matches("no_such_feature_987")})
    }
    @Test fun `bundled cues match hashes duration PCM format peak and quiet boundaries`()=runBlocking {
        val catalog=EditorLibrary.sounds(context)
        assertEquals(13,catalog.sounds.size)
        assertEquals(13,catalog.sounds.map {it.id}.toSet().size)
        var bytes=0
        catalog.sounds.forEach {cue ->
            val data=context.assets.open(cue.asset).use {it.readBytes()};bytes+=data.size
            val buffer=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals("RIFF",String(data,0,4));assertEquals("WAVE",String(data,8,4))
            assertEquals(1,buffer.getShort(20).toInt());assertEquals(1,buffer.getShort(22).toInt())
            assertEquals(44100,buffer.getInt(24));assertEquals(16,buffer.getShort(34).toInt())
            val samples=buffer.getInt(40)/2
            assertEquals(samples*1_000_000L/44100,cue.durationUs)
            val hash=MessageDigest.getInstance("SHA-256").digest(data).joinToString("") {"%02x".format(it)}
            assertEquals(cue.sha256,hash)
            assertTrue(kotlin.math.abs(buffer.getShort(44).toInt())<=32);assertTrue(kotlin.math.abs(buffer.getShort(data.size-2).toInt())<=32)
            val peak=(0 until samples).maxOf {k ->kotlin.math.abs(buffer.getShort(44+k*2).toInt())}
            assertTrue(peak in 10000..27000)
            assertTrue(cue.defaultVolume>0 && cue.defaultVolume<=1)
        }
        assertTrue(bytes<1_100_000)
    }
    @Test fun `cue starts at playhead uses real duration and trims near video end`() {
        val source=Source("whoosh","/tmp/cue","Whoosh","audio/wav",650_000,hasAudio=true)
        val normal=SoundEffects.layer(source,5*SECOND,2*SECOND,.7f)
        assertEquals(2*SECOND,normal.startUs);assertEquals(2*SECOND+650_000,normal.endUs)
        val nearEnd=SoundEffects.layer(source,5*SECOND,4_900_000,.7f)
        assertEquals(4_900_000,nearEnd.startUs);assertEquals(5*SECOND,nearEnd.endUs)
        val atEnd=SoundEffects.layer(source,5*SECOND,5*SECOND,.7f)
        assertEquals(4_350_000,atEnd.startUs);assertEquals(5*SECOND,atEnd.endUs)
        val lastFrame=SoundEffects.layer(source,5*SECOND,4_999_999,.7f)
        assertEquals(MIN_CLIP,lastFrame.endUs-lastFrame.startUs)
        val project=Project(clips=listOf(Clip(outUs=5*SECOND,background=Background())),music=listOf(normal))
        Validator.validate(project,mapOf(source.id to source))
        assertEquals(project,decodeProject(projectJson.encodeToString(Project.serializer(),project)))
        val moved=Layers.shift(project,normal.id,SECOND)
        assertEquals(3*SECOND,moved.music.single().startUs)
        assertTrue(Edits.delete(moved,normal.id).music.isEmpty())
    }
    @Test fun `sound import is lazy reusable restorable and retained by undo history then reclaimed`()=runBlocking {
        val store=Store.get(context)
        val before=store.sources().keys
        val source=EditorLibrary.importSound(context,store,"whip")
        assertEquals(before+source.id,store.sources().keys)
        val file=File(source.path);val modified=file.lastModified()
        assertEquals(source,EditorLibrary.importSound(context,store,"whip"));assertEquals(modified,file.lastModified())
        assertTrue(file.delete())
        assertEquals(source,EditorLibrary.importSound(context,store,"whip"));assertTrue(file.isFile)
        val row=store.create("Sound regression")
        val cue=SoundEffects.layer(source,5*SECOND,SECOND,.7f)
        val p=Project(clips=listOf(Clip(outUs=5*SECOND,background=Background())),music=listOf(cue))
        val saved=store.commit(row.id,row.revision,p)
        val removed=store.commit(row.id,saved.revision,p.copy(music=emptyList()))
        store.pruneUnusedSources(context);assertTrue(file.isFile)
        val undone=store.history(row.id,removed.revision,-1)
        assertEquals(cue,decodeProject(undone.json).music.single())
        for(preview in listOf(false,true)) {
            val plan=RenderPlan.build(p,mapOf(source.id to source),preview)
            assertEquals(2,plan.sequences.size)
            assertFalse(PreviewPipeline.videoGraphFactory(plan).supportsMultipleInputs())
            val item=plan.sequences.last().editedMediaItems.single {it.mediaItem.localConfiguration!=null}
            assertTrue(item.removeVideo)
            assertEquals(android.net.Uri.fromFile(file),item.mediaItem.localConfiguration!!.uri)
            assertEquals(cue.endUs-cue.startUs,item.mediaItem.clippingConfiguration.endPositionUs)
        }
        store.delete(row.id);store.pruneUnusedSources(context)
        assertFalse(file.exists());assertFalse(source.id in store.sources())
    }
}
