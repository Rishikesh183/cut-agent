package com.cutagent.editor.model

import kotlin.math.sin

data class VideoLook(val id: String,val name: String,val group: String,
    val brightness: Float=0f,val contrast: Float=1f,val saturation: Float=1f,val gamma: Float=1f,
    val warmth: Float=0f,val tint: Float=0f,val fade: Float=0f,val sepia: Float=0f)
data class VideoEffectPreset(val id: String,val name: String,val group: String)

/** Original, offline looks/effects. IDs are persistent; the catalog order is the shader ABI. */
object VideoLooks {
    val filters=listOf(
        VideoLook("none","Original","Clean"),VideoLook("natural","Natural","Clean",contrast=1.04f,saturation=1.06f),
        VideoLook("product","Product clean","Clean",brightness=.025f,contrast=1.08f,saturation=1.06f,gamma=1.03f),
        VideoLook("bright","Bright","Clean",brightness=.04f,gamma=1.12f),
        VideoLook("vivid","Vivid","Clean",contrast=1.12f,saturation=1.35f),
        VideoLook("cricket","Cricket punch","Clean",contrast=1.18f,saturation=1.22f,brightness=.01f),
        VideoLook("mono","Black & white","B&W",saturation=0f),
        VideoLook("noir","Noir","B&W",contrast=1.5f,saturation=0f,gamma=.95f),
        VideoLook("silver","Silver","B&W",contrast=1.1f,saturation=0f,gamma=1.12f,fade=.08f),
        VideoLook("sepia","Sepia","Vintage",saturation=.6f,sepia=1f),
        VideoLook("vintage","Vintage","Vintage",contrast=.92f,saturation=.7f,warmth=.4f,fade=.18f,sepia=.3f),
        VideoLook("retro","Retro","Vintage",contrast=1.12f,saturation=.72f,warmth=.25f,tint=.15f,fade=.12f),
        VideoLook("film","Film matte","Vintage",contrast=1.14f,saturation=.85f,fade=.22f,warmth=.1f),
        VideoLook("faded","Faded","Vintage",contrast=.85f,saturation=.8f,fade=.25f),
        VideoLook("cinema","Cinema","Cinema",contrast=1.2f,saturation=.8f,gamma=1.04f,warmth=-.12f),
        VideoLook("moody","Moody","Cinema",brightness=-.04f,contrast=1.18f,saturation=.65f,warmth=-.25f),
        VideoLook("dramatic","Dramatic","Cinema",contrast=1.45f,saturation=.9f,gamma=.95f),
        VideoLook("soft","Soft","Cinema",contrast=.86f,saturation=.9f,gamma=1.08f),
        VideoLook("warm","Warm","Color",warmth=.55f),VideoLook("cool","Cool","Color",warmth=-.55f),
        VideoLook("golden","Golden","Color",brightness=.015f,warmth=.7f,tint=-.1f),
        VideoLook("sunset","Sunset","Color",contrast=1.08f,warmth=.8f,tint=.3f),
        VideoLook("rose","Rose","Color",tint=.5f,fade=.05f),
        VideoLook("arctic","Arctic","Color",warmth=-.6f,tint=-.15f,gamma=1.06f),
        VideoLook("emerald","Emerald","Color",warmth=-.15f,tint=-.45f,saturation=1.15f))
    val effects=listOf(VideoEffectPreset("none","None","Basic"),
        VideoEffectPreset("blur","Soft blur","Basic"),VideoEffectPreset("pixelate","Pixelate","Basic"),
        VideoEffectPreset("invert","Invert","Basic"),VideoEffectPreset("posterize","Posterize","Basic"),
        VideoEffectPreset("duotone","Duotone","Basic"),VideoEffectPreset("edge","Neon edges","Basic"),VideoEffectPreset("sketch","Sketch","Basic"),
        VideoEffectPreset("glitch","Glitch","Retro"),VideoEffectPreset("rgb","RGB split","Retro"),
        VideoEffectPreset("noise","Film grain","Retro"),VideoEffectPreset("vhs","Retro DV / VHS","Retro"),VideoEffectPreset("scanlines","Scanlines","Retro"),
        VideoEffectPreset("shake","Shake","Motion"),VideoEffectPreset("pulse","Pulse","Motion"),
        VideoEffectPreset("zoom","Zoom pulse","Motion"),VideoEffectPreset("flash","Flash","Motion"),
        VideoEffectPreset("lens","Lens distortion","Light & lens"),VideoEffectPreset("glass","Glass ripple","Light & lens"),
        VideoEffectPreset("light_leak","Light leak","Light & lens"),
        VideoEffectPreset("snow","Snow","Atmosphere"),VideoEffectPreset("rain","Rain","Atmosphere"),VideoEffectPreset("confetti","Confetti","Atmosphere"))
    fun filter(id: String)=filters.first {it.id==id}
    fun effectIndex(g: Grade)=effects.indexOfFirst {it.id==g.effect}
    fun shifted(g: Grade,deltaUs: Long)=if(g.effect=="none") g else g.copy(clockOffsetUs=(g.clockOffsetUs+deltaUs).coerceAtLeast(0))
    // Keys, entrances and exits are plain overlay transforms; a rounded card, colour look, frame and shadow are baked into
    // the bitmap once. Such stills need no decoder of their own. Animated effects, mirrors, moving masks and blur still need
    // the full layer pipeline.
    fun photoCacheEligible(layer: ImageLayer)=layer.effects.effect=="none" && layer.effects.mirror=="none" && layer.pointEffects.isEmpty() &&
        layer.keys.none {it.blur>0f || it.maskX!=null || it.maskY!=null} && (layer.mask==Mask() || roundedCard(layer) || circle(layer))
    private fun roundedCard(layer: ImageLayer)=layer.mask.shape=="rounded_rectangle" && !layer.maskCanvas && layer.mask.copy(shape="none",size=1f)==Mask()
    /** A round window or porthole (with an optional ring) bakes once, like a card. */
    private fun circle(layer: ImageLayer)=layer.mask.shape=="circle" && !layer.maskCanvas && layer.mask.feather==0f
    fun pose(g: Grade,timeUs: Long): AnimatedPose {
        val t=(timeUs+g.clockOffsetUs)/1_000_000.0*g.effectSpeed
        val a=g.effectAmount
        return when(g.effect) {
            "shake" ->AnimatedPose(scale=1+.08f*a,x=sin(t*47).toFloat()*.025f*a,y=sin(t*59).toFloat()*.02f*a)
            "zoom" ->AnimatedPose(scale=1+(sin(t*6.283185).toFloat()+1)*.09f*a)
            else ->AnimatedPose()
        }
    }
    fun validate(g: Grade) {
        require(filters.any {it.id==g.look} && effects.any {it.id==g.effect}) {"Unknown filter or effect"}
        require(g.lookAmount in 0f..1f && g.effectAmount in 0f..1f && g.effectSpeed in .25f..3f)
        require(g.warmth in -1f..1f && g.tint in -1f..1f && g.fade in 0f..1f)
        require(g.clockOffsetUs in 0..7L*24*60*60*SECOND)
    }
}
