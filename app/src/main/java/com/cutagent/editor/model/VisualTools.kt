package com.cutagent.editor.model

object VisualTools {
    val mirrors=listOf("none","left","right","top","bottom")
    val shapes=listOf("none","circle","rectangle","rounded_rectangle","linear","diamond")
    fun validate(g: Grade) {
        VideoLooks.validate(g)
        require(g.brightness in -1f..1f && g.contrast in .2f..3f && g.saturation in 0f..3f)
        require(g.gamma in .3f..3f && g.vignette in 0f..1f && g.rotation in -180f..180f)
        require(g.mirror in mirrors)
    }
    fun validate(m: Mask) {
        require(m.shape in shapes)
        require(m.size in .05f..1f && m.x in 0f..1f && m.y in 0f..1f && m.feather in 0f..0.25f && m.angle in -180f..180f)
        require(m.stroke in 0f..40f && Regex("#[0-9A-Fa-f]{6}").matches(m.strokeColor)) {"Invalid mask ring"}
    }
}
