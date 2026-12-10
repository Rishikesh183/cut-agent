package com.cutagent.editor.model

@kotlinx.serialization.Serializable data class EditorFont(
    val id: String,val name: String,val asset: String?=null,
    val category: String="Essentials",val boldAsset: String?=null,val variableWeight: Boolean=false,val boldWeight: Int=700
)
object TextStyle {
    fun customFont(id: String)=Regex("custom_[0-9a-f]{64}").matches(id)
    fun validFont(id: String)=fonts.any {it.id==id} || customFont(id)
    val fonts=listOf(EditorFont("system","Roboto"),EditorFont("inter","Inter","Inter.ttf"),
        EditorFont("poppins","Poppins","Poppins-Regular.ttf",boldAsset="Poppins-SemiBold.ttf"),EditorFont("bebas","Bebas Neue","BebasNeue.ttf"),
        EditorFont("lora","Lora","Lora.ttf"),EditorFont("dancing","Dancing Script","DancingScript.ttf"),
        EditorFont("serif","Serif"),EditorFont("mono","Monospace"),
        EditorFont("anton","Anton","Anton-Regular.ttf","Bold"),
        EditorFont("archivo_black","Archivo Black","ArchivoBlack-Regular.ttf","Bold"),
        EditorFont("barlow_condensed","Barlow Condensed","BarlowCondensed-Regular.ttf","Bold",boldAsset="BarlowCondensed-Bold.ttf"),
        EditorFont("oswald","Oswald","Oswald.ttf","Bold",variableWeight=true),
        EditorFont("teko","Teko","Teko.ttf","Bold",variableWeight=true),
        EditorFont("outfit","Outfit","Outfit.ttf","Modern",variableWeight=true),
        EditorFont("sora","Sora","Sora.ttf","Modern",variableWeight=true),
        EditorFont("montserrat","Montserrat","Montserrat.ttf","Modern",variableWeight=true),
        // The weight top Shorts captions use: Montserrat's black instance, not a synthesized bold.
        EditorFont("montserrat_black","Montserrat Black","Montserrat.ttf","Bold",variableWeight=true,boldWeight=900),
        EditorFont("space_grotesk","Space Grotesk","SpaceGrotesk.ttf","Modern",variableWeight=true),
        EditorFont("playfair","Playfair Display","PlayfairDisplay.ttf","Elegant",variableWeight=true),
        EditorFont("dm_serif","DM Serif Display","DMSerifDisplay-Regular.ttf","Elegant"),
        EditorFont("permanent_marker","Permanent Marker","PermanentMarker-Regular.ttf","Handwritten"),
        EditorFont("caveat","Caveat","Caveat.ttf","Handwritten",variableWeight=true),
        EditorFont("noto_telugu","Noto Sans Telugu","NotoSansTelugu.ttf","Telugu",variableWeight=true),
        // Caption faces: chunky display fonts creators use for word-by-word Shorts captions.
        EditorFont("bangers","Bangers","Bangers-Regular.ttf","Pop"),
        EditorFont("luckiest_guy","Luckiest Guy","LuckiestGuy-Regular.ttf","Pop"),
        EditorFont("lilita_one","Lilita One","LilitaOne-Regular.ttf","Pop"),
        EditorFont("titan_one","Titan One","TitanOne-Regular.ttf","Pop"),
        EditorFont("paytone_one","Paytone One","PaytoneOne-Regular.ttf","Pop"),
        EditorFont("bungee","Bungee","Bungee-Regular.ttf","Pop"),
        EditorFont("rubik","Rubik","Rubik.ttf","Bold",variableWeight=true,boldWeight=900),
        EditorFont("kanit_italic","Kanit Italic","Kanit-SemiBoldItalic.ttf","Sport",boldAsset="Kanit-ExtraBoldItalic.ttf"),
        EditorFont("russo_one","Russo One","RussoOne-Regular.ttf","Sport"),
        EditorFont("bricolage","Bricolage Grotesque","BricolageGrotesque.ttf","Modern",variableWeight=true,boldWeight=800),
        EditorFont("baloo_tammudu","Baloo Tammudu 2","BalooTammudu2.ttf","Telugu",variableWeight=true,boldWeight=800))
    val fontCategories=listOf("Essentials","Pop","Bold","Sport","Modern","Elegant","Handwritten","Telugu")
    fun reflow(title: Title,box: SelectionBox,delta: TransformDelta,viewWidth: Float): Title {
        // Horizontal grips choose a wrapping width. Vertical grips choose more/fewer
        // lines by narrowing/widening the column; letters retain their proportions.
        val width=box.width/viewWidth/title.scale
        val wrap=(width*delta.stretchX/delta.stretchY).coerceIn(.04f,2f)
        return title.copy(wrapWidth=wrap,stretchX=1f,stretchY=1f)
    }
}
