package com.cutagent.editor.data

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.cutagent.editor.engine.FontBook
import com.cutagent.editor.model.EditorFont

/** The one list of imported fonts, shared by the video editor and the photo editor. Files live once in
 * [CustomFonts] under a content hash, so importing the same font from either editor never makes a copy. */
object FontLibrary {
    var imported by mutableStateOf<List<EditorFont>>(emptyList());private set
    @Volatile private var loaded=false

    fun load(context: Context) {if(!loaded) refresh(context)}
    fun refresh(context: Context) {imported=CustomFonts.list(context.applicationContext);loaded=true}

    suspend fun import(context: Context,uri: Uri): EditorFont {
        val app=context.applicationContext
        val font=CustomFonts.import(app,uri)
        FontBook.prepare(app)  // a font that was missing was cached as the fallback; forget that
        refresh(app)
        return font
    }
}
