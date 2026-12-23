package com.cutagent.editor.engine

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Typeface
import com.cutagent.editor.model.TextStyle
import com.cutagent.editor.data.CustomFonts
import java.io.File

object FontBook {
    @Volatile private var assets: AssetManager?=null
    private var directory: File?=null
    private val cache=mutableMapOf<Pair<String,Boolean>,Typeface>()
    /** Line height multiplier per font. Condensed display faces ship very tall line metrics (Anton: 1.5 em), so
     * a two-line title opened a gap wider than the letters; these bring every face to about 1.1-1.2 em. */
    fun lineSpacing(id: String): Float=when(id) {"anton" ->.78f;"montserrat","montserrat_black","poppins","archivo_black" ->.9f
        "barlow_condensed" ->.95f;"kanit_italic" ->.85f;"paytone_one" ->.85f;"bungee" ->.9f
        "baloo_tammudu" ->.58f;else ->1f}
    @Synchronized fun prepare(context: Context) {assets=context.applicationContext.assets;directory=CustomFonts.directory(context);cache.clear();weights.clear()}
    /** Prepares once; later callers (the photo editor) reuse the shared cache instead of clearing it. */
    @Synchronized fun ensure(context: Context) {if(assets==null) prepare(context)}
    private val weights=mutableMapOf<Pair<String,Int>,Typeface>()
    /** A real weight for variable faces (Inter 600, Montserrat 900); other faces use their bold file from 650. */
    @Synchronized fun weighted(id: String,weight: Int): Typeface {
        val font=TextStyle.fonts.firstOrNull {it.id==id}
        val manager=assets
        if(font?.asset==null || manager==null || !(font.variableWeight || id=="inter")) return typeface(id,weight>=650)
        return weights.getOrPut(id to weight) {
            runCatching {Typeface.Builder(manager,"fonts/"+font.asset).setFontVariationSettings("'wght' $weight").setWeight(weight).build()}
                .getOrNull() ?: typeface(id,weight>=650)
        }
    }
    /** Drops weighted faces only (photo editor closing); the shared regular/bold cache stays for the video editor. */
    @Synchronized fun trimWeights() {weights.clear()}
    @Synchronized fun typeface(id: String,bold: Boolean): Typeface=cache.getOrPut(id to bold) {
        if(TextStyle.customFont(id)) {
            val file=directory?.let {File(it,"$id.font")}
            val base=if(file?.isFile==true) runCatching {Typeface.createFromFile(file)}.getOrDefault(Typeface.DEFAULT) else Typeface.DEFAULT
            return@getOrPut Typeface.create(base,if(bold) Typeface.BOLD else Typeface.NORMAL)
        }
        val font=TextStyle.fonts.firstOrNull {it.id==id} ?: error("Unknown font")
        val base=if(font.asset!=null) {
            val manager=assets
            if(manager==null) Typeface.DEFAULT else {
                val path="fonts/"+(if(bold) font.boldAsset ?: font.asset else font.asset)
                if(font.variableWeight) {
                    val weight=if(bold) font.boldWeight else 400
                    // Instantiate the real weight axis; do not synthesize bold from a
                    // variable font's default instance. Shared by preview and export.
                    return@getOrPut requireNotNull(Typeface.Builder(manager,path)
                        .setFontVariationSettings("'wght' $weight").setWeight(weight).build())
                }
                Typeface.createFromAsset(manager,path)
            }
        } else Typeface.create(when(id) {"serif" ->"serif";"mono" ->"monospace";else ->"sans-serif"},Typeface.NORMAL)
        Typeface.create(base,if(bold) Typeface.BOLD else Typeface.NORMAL)
    }
}
