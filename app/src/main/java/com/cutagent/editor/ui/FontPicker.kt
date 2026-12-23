package com.cutagent.editor.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cutagent.editor.EditorViewModel
import com.cutagent.editor.engine.FontBook
import com.cutagent.editor.model.TextStyle

@Composable internal fun FontPicker(vm: EditorViewModel,selected: String,bold: Boolean=false,onSelect: (String)->Unit) {
    val select by rememberUpdatedState(onSelect)
    FontPicker(selected,bold,vm.busy,beforeImport=vm::flushAutoSave,importFont={uri ->vm.importFont(uri) {select(it.id)}},onSelect=onSelect)
}

/** The shared picker: bundled fonts by category plus the device library ([FontLibrary]), used by both editors. */
@Composable internal fun FontPicker(selected: String,bold: Boolean,busy: Boolean,beforeImport: ()->Unit={},
                                    importFont: (android.net.Uri)->Unit,onSelect: (String)->Unit) {
    val imported=com.cutagent.editor.data.FontLibrary.imported
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {uri ->
        if(uri!=null) importFont(uri)
    }
    val current=TextStyle.fonts.firstOrNull {it.id==selected}
    var category by remember {mutableStateOf(current?.category ?: "Essentials")}
    LaunchedEffect(selected) {if(current!=null) category=current.category}
    val fonts=remember(category) {TextStyle.fonts.filter {it.category==category}}
    val row=rememberLazyListState()
    LaunchedEffect(category,selected) {row.scrollToItem(fonts.indexOfFirst {it.id==selected}.coerceAtLeast(0))}
    Text("Font · "+(current?.name ?: imported.firstOrNull {it.id==selected}?.name ?: "Custom"),color=Muted,fontSize=11.sp)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        TextStyle.fontCategories.forEach {group ->FilterChip(selected=category==group,onClick={category=group},label={Text(group)})}
    }
    // Only visible font cards load typefaces; browsing does not eagerly load the pack.
    LazyRow(Modifier.fillMaxWidth().testTag("bundled-fonts"),state=row,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        items(fonts,key={it.id}) {font ->FilterChip(selected=selected==font.id,onClick={onSelect(font.id)},label={
            Text(font.name,fontFamily=FontFamily(FontBook.typeface(font.id,bold)))
        })}
    }
    if(current!=null) Text(if(current.category=="Telugu") "తెలుగు · ఆట మొదలు" else "Aa · Match day 123",
        fontFamily=FontFamily(FontBook.typeface(current.id,bold)),fontSize=22.sp)
    OutlinedButton(onClick={beforeImport();picker.launch(arrayOf("*/*"))},enabled=!busy) {Text("+ Add custom font · TTF / OTF")}
    if(imported.isNotEmpty()) {
        Text("My fonts · saved on this device",color=Muted,fontSize=11.sp)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            imported.forEach {font ->FilterChip(selected=selected==font.id,onClick={onSelect(font.id)},label={
                Text(font.name,fontFamily=FontFamily(FontBook.typeface(font.id,false)))
            })}
        }
    }
    if(TextStyle.customFont(selected) && imported.none {it.id==selected}) Text(
        "This edit's custom font is missing. Reimport the same file to restore it; Roboto is used until then.",fontSize=11.sp,color=Muted)
}
