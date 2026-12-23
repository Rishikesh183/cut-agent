package com.cutagent.editor.model

/** Apply changed style fields to a caption group without touching its words or timing.
 * Mounting controls on a mixed-style group is a no-op until the user changes a field. */
object CaptionStyleEdits {
    fun individual(before: Title,after: Title): Title {
        if(before.captionGroupId.isBlank()) return after
        val changed=before.font!=after.font || before.size!=after.size || before.bold!=after.bold ||
            before.color!=after.color || before.decoration!=after.decoration || before.wordStyle!=after.wordStyle ||
            before.capitalize!=after.capitalize || before.entrance!=after.entrance
        return if(changed) after.copy(customCaptionStyle=true) else after
    }
    fun apply(p: Project,before: Title,after: Title,preset: Boolean=false): Project {
        require(before.id==after.id && before.captionGroupId.isNotEmpty() && before.captionGroupId==after.captionGroupId)
        return p.copy(titles=p.titles.map {t ->if(t.captionGroupId!=before.captionGroupId || t.customCaptionStyle) t else t.copy(
            size=if(preset || before.size!=after.size) after.size else t.size,
            bold=if(preset || before.bold!=after.bold) after.bold else t.bold,
            font=if(preset || before.font!=after.font) after.font else t.font,
            color=if(preset || before.color!=after.color) after.color else t.color,
            decoration=if(preset || before.decoration!=after.decoration) after.decoration else t.decoration,
            wordStyle=if(preset || before.wordStyle!=after.wordStyle) after.wordStyle else t.wordStyle,
            capitalize=if(preset || before.capitalize!=after.capitalize) after.capitalize else t.capitalize,
            entrance=if(preset) after.entrance else t.entrance)})
    }
}
