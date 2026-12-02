package com.cutagent.editor.data

import android.net.Uri
import com.cutagent.editor.engine.FontBook
import com.cutagent.editor.model.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class CustomFontsTest {
    private val context get()=RuntimeEnvironment.getApplication()
    @Test fun `font import copies validates deduplicates and survives losing original picker file`()=runBlocking {
        val file=File(context.cacheDir,"My Poppins.ttf")
        context.assets.open("fonts/Poppins-Regular.ttf").use {input ->file.outputStream().use {input.copyTo(it)}}
        val font=CustomFonts.import(context,Uri.fromFile(file))
        assertTrue(TextStyle.customFont(font.id));assertEquals("My Poppins",font.name)
        assertEquals(font,CustomFonts.import(context,Uri.fromFile(file)))
        file.delete()
        assertEquals(listOf(font),CustomFonts.list(context))
        FontBook.prepare(context)
        assertNotNull(FontBook.typeface(font.id,false));assertNotNull(FontBook.typeface(font.id,true))
        val p=Project(clips=listOf(Clip(outUs=SECOND,background=Background())),titles=listOf(Title(text="Imported",font=font.id,endUs=SECOND)))
        Validator.validate(p,emptyMap())
        assertEquals(font.id,decodeProject(projectJson.encodeToString(Project.serializer(),p)).titles.single().font)
    }
    @Test fun `invalid truncated oversized and zip fonts leave no library entries or pending files`()=runBlocking {
        val before=CustomFonts.list(context)
        val file=File(context.cacheDir,"bad.ttf")
        for(data in listOf(byteArrayOf(0x50,0x4b,3,4),byteArrayOf(0,1,0,0,0,50,0,0,0,0,0,0),ByteArray(30))) {
            file.writeBytes(data)
            assertTrue(runCatching {CustomFonts.import(context,Uri.fromFile(file))}.isFailure)
        }
        java.io.RandomAccessFile(file,"rw").use {it.setLength(CustomFonts.MAX_BYTES+1L)}
        assertTrue(runCatching {CustomFonts.import(context,Uri.fromFile(file))}.isFailure)
        assertEquals(before,CustomFonts.list(context))
        assertTrue(CustomFonts.directory(context).listFiles().orEmpty().none {it.name.endsWith(".pending")})
    }
    @Test fun `font ids never accept paths and missing custom files safely fall back`() {
        for(id in listOf("../font.ttf","custom_../test","custom_"+"A".repeat(64),"https://font")) assertFalse(TextStyle.validFont(id))
        val id="custom_"+"a".repeat(64)
        assertTrue(TextStyle.validFont(id));FontBook.prepare(context)
        assertNotNull(FontBook.typeface(id,false))
    }
}
