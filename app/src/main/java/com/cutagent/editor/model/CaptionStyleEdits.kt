package com.cutagent.editor.model

/** Apply changed style fields to a caption group without touching its words or timing.
 * Mounting controls on a mixed-style group is a no-op until the user changes a field. */
object CaptionStyleEdits {
    fun apply(p: Project,before: Title,after: Title,preset: Boolean=false): Project {
        require(before.id==after.id && before.captionGroupId.isNotEmpty() && before.captionGroupId==after.captionGroupId)
        return p.copy(titles=p.titles.map {t ->if(t.captionGroupId!=before.captionGroupId) t else t.copy(
            size=if(preset || before.size!=after.size) after.size else t.size,
            bold=if(preset || before.bold!=after.bold) after.bold else t.bold,
            font=if(preset || before.font!=after.font) after.font else t.font,
            color=if(preset || before.color!=after.color) after.color else t.color,
            decoration=if(preset || before.decoration!=after.decoration) after.decoration else t.decoration,
            wordStyle=if(preset || before.wordStyle!=after.wordStyle) after.wordStyle else t.wordStyle,
            capitalize=if(before.capitalize!=after.capitalize) after.capitalize else t.capitalize,
            entrance=if(preset) after.entrance else t.entrance)})
    }
}
