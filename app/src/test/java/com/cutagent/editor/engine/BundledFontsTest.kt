package com.cutagent.editor.engine

import android.graphics.Typeface
import com.cutagent.editor.model.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BundledFontsTest {
    private val context get()=RuntimeEnvironment.getApplication()

    @Test fun `curated catalog matches packaged licensed assets and pinned hashes`() {
        val pack=JSONObject(context.assets.open("fonts/google-pack.json").bufferedReader().use {it.readText()})
        assertEquals(1,pack.getInt("schemaVersion"))
        assertTrue(pack.getString("commit").matches(Regex("[0-9a-f]{40}")))
        val entries=pack.getJSONArray("fonts")
        val added=TextStyle.fonts.filter {it.category!="Essentials"}
        assertEquals(15,added.size);assertEquals(added.size,entries.length())
        val ids=mutableSetOf<String>()
        for(i in 0 until entries.length()) {
            val entry=entries.getJSONObject(i);val id=entry.getString("id")
            assertTrue(ids.add(id))
            val font=added.single {it.id==id}
            assertEquals(font.name,entry.getString("name"));assertEquals(font.category,entry.getString("category"))
            assertEquals(font.asset,entry.getString("asset"));assertEquals(font.variableWeight,entry.getBoolean("variableWeight"))
            assertEquals(font.boldAsset,if(entry.isNull("boldAsset")) null else entry.getString("boldAsset"))
            val files=entry.getJSONArray("files")
            val paths=mutableSetOf<String>()
            for(j in 0 until files.length()) {
                val file=files.getJSONObject(j);val asset=file.getString("asset");paths.add(asset)
                val data=context.assets.open("fonts/$asset").use {it.readBytes()}
                assertEquals(file.getInt("bytes"),data.size)
                val hash=MessageDigest.getInstance("SHA-256").digest(data).joinToString("") {"%02x".format(it)}
                assertEquals(asset,file.getString("sha256"),hash)
                assertTrue(file.getString("source").startsWith("https://raw.githubusercontent.com/google/fonts/${pack.getString("commit")}/"))
            }
            assertTrue(paths.contains(font.asset));if(font.boldAsset!=null) assertTrue(paths.contains(font.boldAsset))
            assertTrue(paths.contains(entry.getString("licenseAsset")))
            val license=context.assets.open("fonts/"+entry.getString("licenseAsset")).bufferedReader().use {it.readText()}
            assertTrue(license.contains(if(entry.getString("license")=="Apache-2.0") "Apache License" else "SIL OPEN FONT LICENSE"))
        }
        assertEquals(added.map {it.id}.toSet(),ids)
        assertEquals(TextStyle.fonts.size,TextStyle.fonts.map {it.id}.toSet().size)
        assertEquals(TextStyle.fontCategories.toSet(),TextStyle.fonts.map {it.category}.toSet())
    }

    @Test fun `real regular and bold weights are cached and rasterize English and Telugu`() {
        FontBook.prepare(context)
        for(font in TextStyle.fonts.filter {it.category!="Essentials"}) {
            for(bold in listOf(false,true)) {
                val typeface=FontBook.typeface(font.id,bold)
                assertNotEquals(font.name,Typeface.DEFAULT,typeface)
                assertSame(typeface,FontBook.typeface(font.id,bold))
                if(font.variableWeight) assertEquals(font.name,if(bold) font.boldWeight else 400,typeface.weight)
                val text=if(font.id=="noto_telugu") "తెలుగు ఆట మొదలు" else "Match day 123"
                val bitmap=TitleRaster.bitmap(Title(text=text,font=font.id,bold=bold,endUs=SECOND),Output(720,1280))
                try {
                    val pixels=IntArray(bitmap.width*bitmap.height);bitmap.getPixels(pixels,0,bitmap.width,0,0,bitmap.width,bitmap.height)
                    assertTrue(font.name,pixels.any {it ushr 24!=0})
                } finally {bitmap.recycle()}
            }
        }
    }

    @Test fun `new font IDs round trip through saved titles without changing old font metadata`() {
        val legacy=projectJson.decodeFromString(EditorFont.serializer(),"""{"id":"custom_${"b".repeat(64)}","name":"My font"}""")
        assertNull(legacy.asset);assertNull(legacy.boldAsset);assertFalse(legacy.variableWeight)
        for(font in TextStyle.fonts) {
            val project=Project(clips=listOf(Clip(outUs=SECOND,background=Background())),
                titles=listOf(Title(text="Font",font=font.id,endUs=SECOND)))
            Validator.validate(project,emptyMap())
            assertEquals(font.id,decodeProject(projectJson.encodeToString(Project.serializer(),project)).titles.single().font)
        }
        assertEquals("Poppins-SemiBold.ttf",TextStyle.fonts.single {it.id=="poppins"}.boldAsset)
    }
}
