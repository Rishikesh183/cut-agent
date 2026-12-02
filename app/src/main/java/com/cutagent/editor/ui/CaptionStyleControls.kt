package com.cutagent.editor.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cutagent.editor.engine.FontBook
import com.cutagent.editor.model.CaptionWordStyle

/** One expandable color wheel keeps the bottom editor usable on small screens. */
@Composable internal fun CaptionStyleControls(color: String,style: CaptionWordStyle,
    onColor: (String)->Unit,onStyle: (CaptionWordStyle)->Unit,capitalize: Boolean=false) {
    var role by remember(style.pattern) {mutableStateOf("Text")}
    var expanded by remember(style.pattern) {mutableStateOf(false)}
    val alternating=style.pattern=="alternating"
    val spotlight=style.pattern=="spotlight"
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical=12.dp),
        horizontalArrangement=Arrangement.spacedBy(5.dp)) {
        listOf("Today","it","was","great","game").forEachIndexed {index,word ->
            val hex=if(alternating && index%2==1) style.secondaryColor else color
            Text(if(capitalize) word.uppercase(java.util.Locale.ROOT) else word,color=Color(android.graphics.Color.parseColor(hex)),fontWeight=FontWeight.Bold,
                fontFamily=FontFamily(FontBook.typeface("poppins",true)),
                fontSize=(if(alternating && index%2==1) 16*style.emphasisScale else 16f).sp,
                modifier=Modifier.background(if(spotlight && index==0) Color(android.graphics.Color.parseColor(style.highlightColor)) else Color.Transparent,
                    RoundedCornerShape(5.dp)).padding(horizontal=if(spotlight) 4.dp else 0.dp,vertical=3.dp))
        }
    }
    Text(when {
        alternating ->"Odd words use color 1; even words use color 2 and a larger size. The pattern stays fixed when colors change."
        spotlight ->"All words keep one text color. The padded box advances one word at a time during playback."
        else ->"One text color for the whole caption."
    },color=Muted,fontSize=11.sp)
    TextButton(onClick={expanded=!expanded}) {Text(if(expanded) "Hide caption colors" else "Customize caption colors")}
    if(expanded) {
        val roles=if(alternating) listOf("Text" to "Color 1 · odd words","Accent" to "Color 2 · even words")
            else if(spotlight) listOf("Text" to "Text color","Highlight" to "Word box color") else listOf("Text" to "Text color")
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
        if(spotlight) {
            Adjust("Word box padding",style.padding,0f..24f,{onStyle(style.copy(padding=it))})
            Adjust("Word box rounding",style.cornerRadius,0f..24f,{onStyle(style.copy(cornerRadius=it))})
        }
    }
}
