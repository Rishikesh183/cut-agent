package com.cutagent.editor.data

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],manifest=Config.NONE)
class DownloadStoreTest {
    @get:Rule val files=TemporaryFolder()
    private class Downloads(val file: File,val rejectPublish: Boolean=false): ContentProvider() {
        var values=ContentValues();var published=false;var deleted=false
        override fun onCreate()=true
        override fun insert(uri: Uri,values: ContentValues?): Uri {
            this.values=ContentValues(values);return Uri.parse("content://media/external/downloads/42")
        }
        override fun openFile(uri: Uri,mode: String)=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE or ParcelFileDescriptor.MODE_WRITE_ONLY)
        override fun update(uri: Uri,values: ContentValues?,selection: String?,selectionArgs: Array<out String>?): Int {
            if(rejectPublish) return 0
            this.values.putAll(values);published=true;return 1
        }
        override fun delete(uri: Uri,selection: String?,selectionArgs: Array<out String>?): Int {deleted=true;file.delete();return 1}
        override fun getType(uri: Uri)=values.getAsString(MediaStore.Downloads.MIME_TYPE)
        override fun query(uri: Uri,projection: Array<out String>?,selection: String?,selectionArgs: Array<out String>?,sortOrder: String?): Cursor?=null
    }
    private fun provider(failPublish: Boolean=false): Downloads {
        val context=RuntimeEnvironment.getApplication()
        return Downloads(files.newFile(),failPublish).also {
            it.attachInfo(context,ProviderInfo().apply {authority="media"})
            ShadowContentResolver.registerProviderInternal("media",it)
        }
    }
    @Test fun `UTF8 caption file is published in Downloads only after all bytes have been written`()=runBlocking {
        val p=provider();val text="Hello తెలుగు 🎉"
        val uri=DownloadStore.save(RuntimeEnvironment.getApplication().contentResolver,"Captions.srt","application/x-subrip") {
            assertEquals(1,p.values.getAsInteger(MediaStore.Downloads.IS_PENDING).toInt())
            assertFalse(p.published);it.write(text.toByteArray(Charsets.UTF_8))
        }
        assertEquals("content://media/external/downloads/42",uri.toString())
        assertEquals(text,p.file.readText(Charsets.UTF_8));assertTrue(p.published);assertFalse(p.deleted)
        assertEquals("Download/CutAgent",p.values.getAsString(MediaStore.Downloads.RELATIVE_PATH))
        assertEquals("application/x-subrip",p.values.getAsString(MediaStore.Downloads.MIME_TYPE))
        assertEquals(0,p.values.getAsInteger(MediaStore.Downloads.IS_PENDING).toInt())
    }
    @Test fun `failed cancelled or unpublishable writes delete the incomplete public row`()=runBlocking {
        for(mode in listOf("io","cancel","publish")) {
            val p=provider(mode=="publish")
            val result=runCatching {DownloadStore.save(RuntimeEnvironment.getApplication().contentResolver,"partial.m4a","audio/mp4") {
                it.write(byteArrayOf(1,2,3))
                when(mode) {"io" ->throw IOException("No space");"cancel" ->throw CancellationException("Cancelled")}
            }}
            assertTrue(result.isFailure);assertTrue(p.deleted);assertFalse(p.published);assertFalse(p.file.exists())
        }
    }
    @Test fun `download filenames cannot escape their folder using project names`() {
        val name=DownloadStore.name("../project\\name\nwith:characters", "srt")
        assertTrue(name.startsWith("CutAgent-"));assertTrue(name.endsWith(".srt"))
        assertFalse(name.contains('/'));assertFalse(name.contains('\\'));assertFalse(name.contains('\n'));assertFalse(name.contains(':'))
    }
}
