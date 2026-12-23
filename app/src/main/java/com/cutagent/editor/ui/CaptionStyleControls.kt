package com.cutagent.editor.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextStyle as ComposeTextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cutagent.editor.captions.CaptionPreset
import com.cutagent.editor.captions.Captioning
import com.cutagent.editor.engine.FontBook
import com.cutagent.editor.model.CaptionWordStyle
import com.cutagent.editor.model.CaptionWords
import com.cutagent.editor.model.TextDecoration

private fun hex(value: String)=Color(android.graphics.Color.parseColor(value))

/** Two sample words drawn the way the caption will look: font, colors, plate, glow and the spoken-word pattern. */
@Composable private fun CaptionSample(words: List<String>,font: String,bold: Boolean,color: String,style: CaptionWordStyle,
    decoration: TextDecoration,active: Int,fontSize: Float,capitalize: Boolean) {
    val family=remember(font,bold) {FontFamily(FontBook.typeface(font,bold))}
    val shadow=when(decoration.shadow) {
        "glow" ->Shadow(hex(decoration.shadowColor),Offset.Zero,14f)
        "hard" ->Shadow(hex(decoration.shadowColor),Offset(2.5f,4f),1f)
        "soft" ->Shadow(Color.Black,Offset(0f,2f),3f)
        else ->null
    }
    val lines=decoration.background.isNotEmpty() && decoration.backgroundMode=="lines"
    Row(Modifier.then(if(lines) Modifier.background(hex(decoration.background).copy(alpha=decoration.backgroundOpacity),
            RoundedCornerShape(6.dp)).padding(horizontal=6.dp,vertical=2.dp) else Modifier),
        horizontalArrangement=Arrangement.spacedBy(4.dp),verticalAlignment=Alignment.CenterVertically) {
        words.forEachIndexed {index,word ->
            val look=if(style.pattern=="spotlight") null else CaptionWords.look(style,index,active,
                if(style.pattern=="gold_focus") CaptionWords.mark(words.joinToString(" ")) else -1)
            val box=(style.pattern=="spotlight" && index==active) ||
                (style.pattern=="paper_mark" && index==CaptionWords.mark(words.joinToString(" ")) && index<=active)
            Text(if(capitalize) word.uppercase(java.util.Locale.ROOT) else word,
                style=ComposeTextStyle(color=hex(look?.color ?: color),fontFamily=family,fontWeight=if(bold) FontWeight.Bold else FontWeight.Normal,
                    fontSize=fontSize.sp,shadow=shadow),
                modifier=Modifier.alpha(look?.alpha?.coerceAtLeast(if(style.pattern=="reveal") .15f else 0f) ?: 1f)
                    .scale(if(look!=null && style.pattern!="alternating") look.scale else 1f)
                    .then(if(box) Modifier.background(hex(style.highlightColor),RoundedCornerShape(4.dp)).padding(horizontal=3.dp) else Modifier))
        }
    }
}

/** Preset tiles show each look in its own font and colors, so the choice is visual rather than a list of names. */
@Composable internal fun CaptionPresetRow(selected: String?,onPick: (CaptionPreset)->Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical=6.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Captioning.presets.forEach {preset ->
            val chosen=preset.id==selected
            Column(Modifier.width(112.dp).clickable {onPick(preset)},horizontalAlignment=Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height(58.dp).background(Color(0xFF2A3140),RoundedCornerShape(10.dp))
                    .border(if(chosen) 2.dp else 1.dp,if(chosen) Lime else Color.White.copy(alpha=.08f),RoundedCornerShape(10.dp)),
                    contentAlignment=Alignment.Center) {
                    CaptionSample(listOf("Big","win"),preset.font,preset.bold,preset.color,preset.wordStyle,preset.decoration,
                        active=1,fontSize=15f,capitalize=preset.capitalize)
                }
                Text(preset.label,fontSize=10.sp,color=if(chosen) Lime else Muted,maxLines=1,modifier=Modifier.padding(top=3.dp))
            }
        }
    }
}

/** One expandable color wheel keeps the bottom editor usable on small screens. */
@Composable internal fun CaptionStyleControls(color: String,style: CaptionWordStyle,
    onColor: (String)->Unit,onStyle: (CaptionWordStyle)->Unit,capitalize: Boolean=false,
    font: String="poppins",bold: Boolean=true,decoration: TextDecoration=TextDecoration(strokeWidth=2f)) {
    var role by remember(style.pattern) {mutableStateOf("Text")}
    var expanded by remember(style.pattern) {mutableStateOf(false)}
    val alternating=style.pattern=="alternating"
    val spotlight=style.pattern in listOf("spotlight","paper_mark")
    val highlighted=CaptionWords.timed(style.pattern)
    Box(Modifier.fillMaxWidth().padding(vertical=10.dp).background(Color(0xFF2A3140),RoundedCornerShape(12.dp)).padding(vertical=14.dp),
        contentAlignment=Alignment.Center) {
        CaptionSample(if(style.pattern in CaptionWords.animated) listOf("After","52","runs") else listOf("Today","it","was","great"),
            font,bold,color,style,decoration,active=1,fontSize=18f,capitalize=capitalize)
    }
    Choice("Word pattern",CaptionWords.patterns,style.pattern,{onStyle(style.copy(pattern=it))})
    Text(when(style.pattern) {
        "alternating" ->"Odd words use color 1; even words use color 2 and a larger size. The pattern stays fixed when colors change."
        "spotlight" ->"All words keep one text color. A padded box moves to each word as it is spoken."
        "karaoke" ->"The spoken word lights up in the highlight color and pops larger."
        "progress" ->"Words fill with the highlight color as they are spoken, like karaoke lyrics."
        "reveal" ->"Words appear one at a time as they are spoken; the newest word is highlighted."
        "focus" ->"The spoken word is bright; the rest of the caption is dimmed."
        "gold_focus" ->"Upcoming words are dimmed. A number or the longest word stays highlighted once spoken."
        "paper_mark" ->"Words build in sequence. A strip stays under a number or the longest word."
        "signal_type" ->"Letters type in during each spoken word. The current word is amber by default."
        "punch" ->"Each word bounces into place in 150 ms."
        "soft_rise" ->"Words rise and fade in over 200 ms."
        else ->"One text color for the whole caption."
    },color=Muted,fontSize=11.sp)
    if(highlighted) Text("The highlight follows the voice when captions were generated with speech sync; otherwise it is estimated.",color=Muted,fontSize=11.sp)
    TextButton(onClick={expanded=!expanded}) {Text(if(expanded) "Hide caption colors" else "Customize caption colors")}
    if(expanded) {
        val roles=when {
            alternating ->listOf("Text" to "Color 1 · odd words","Accent" to "Color 2 · even words")
            spotlight ->listOf("Text" to "Text color","Highlight" to "Word box color")
            highlighted ->listOf("Text" to "Text color","Highlight" to "Spoken word color")
            else ->listOf("Text" to "Text color")
        }
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            roles.forEach {(id,label) ->FilterChip(selected=role==id,onClick={role=id},label={Text(label,fontSize=11.sp)})}
        }
        val selected=when(role) {"Accent" ->style.secondaryColor;"Highlight" ->style.highlightColor;else ->color}
        ColorWheelPicker(selected) {value ->when(role) {
            "Accent" ->onStyle(style.copy(secondaryColor=value))
            "Highlight" ->onStyle(style.copy(highlightColor=value))
            else ->onColor(value)
        }}
        if(alternating) Adjust("Even-word size · %",style.emphasisScale*100,100f..150f,{onStyle(style.copy(emphasisScale=it/100))})
        if(style.pattern in listOf("karaoke","reveal")) Adjust("Spoken word size · %",style.emphasisScale*100,100f..150f,{onStyle(style.copy(emphasisScale=it/100))})
        if(spotlight) {
            Adjust("Word box padding",style.padding,0f..24f,{onStyle(style.copy(padding=it))})
            Adjust("Word box rounding",style.cornerRadius,0f..24f,{onStyle(style.copy(cornerRadius=it))})
        }
    }
}
