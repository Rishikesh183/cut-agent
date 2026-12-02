package com.cutagent.editor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cutagent.editor.data.EditorLibrary
import com.cutagent.editor.model.GuideCatalog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable internal fun GuideScreen(onClose: ()->Unit) {
    BackHandler(onBack=onClose)
    val context=LocalContext.current.applicationContext
    val scope=rememberCoroutineScope()
    var guide by remember {mutableStateOf<GuideCatalog?>(null)}
    var error by remember {mutableStateOf<String?>(null)}
    var attempt by remember {mutableIntStateOf(0)}
    var query by rememberSaveable {mutableStateOf("")}
    var category by rememberSaveable {mutableStateOf("All")}
    var expanded by rememberSaveable {mutableStateOf<String?>("start.first-edit")}
    var jumpTo by remember {mutableStateOf<String?>(null)}
    val listState=androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(attempt) {
        error=null
        try {guide=EditorLibrary.guide(context)} catch(e: CancellationException) {throw e}
        catch(_: Exception) {error="The offline guide could not be opened."}
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(8.dp),verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick=onClose) {Icon(Icons.Outlined.ArrowBack,"Back to Home")}
            Column(Modifier.weight(1f)) {
                Text("Editor guide",fontSize=22.sp,fontWeight=FontWeight.Bold)
                Text("Find a tool. Learn a new trick.",color=Muted,fontSize=12.sp)
            }
        }
        OutlinedTextField(query,{query=it},singleLine=true,label={Text("Search features or buttons")},
            leadingIcon={Icon(Icons.Outlined.Search,null)},
            trailingIcon={if(query.isNotEmpty()) IconButton(onClick={query=""}) {Icon(Icons.Outlined.Close,"Clear search")}},
            modifier=Modifier.fillMaxWidth().padding(horizontal=16.dp))
        val catalog=guide
        if(catalog!=null) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=16.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                (listOf("All")+catalog.articles.map {it.category}.distinct()).forEach {name ->
                    FilterChip(selected=category==name,onClick={category=name;scope.launch {listState.scrollToItem(0)}},label={Text(name)})
                }
            }
            val visible=catalog.articles.filter {(category=="All" || it.category==category) && it.matches(query)}
            LaunchedEffect(jumpTo,visible) {
                jumpTo?.let {id ->visible.indexOfFirst {it.id==id}.takeIf {it>=0}?.let {listState.scrollToItem(it)};jumpTo=null}
            }
            LazyColumn(state=listState,modifier=Modifier.weight(1f),contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                if(visible.isEmpty()) item {Text("No matching guide entries. Try “crop”, “text” or “sound”.",color=Muted)}
                items(visible,key={it.id}) {article ->
                    Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=Panel)) {
                        Column(Modifier.fillMaxWidth().clickable {expanded=if(expanded==article.id) null else article.id}.padding(16.dp)) {
                            Text(article.category.uppercase(),fontSize=10.sp,color=Lime,letterSpacing=1.sp)
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Text(article.title,fontWeight=FontWeight.SemiBold,modifier=Modifier.weight(1f))
                                Icon(if(expanded==article.id) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                    if(expanded==article.id) "Collapse ${article.title}" else "Expand ${article.title}",tint=Muted)
                            }
                            Text(article.summary,color=Muted,fontSize=13.sp)
                        }
                        if(expanded==article.id) Column(Modifier.fillMaxWidth().padding(start=16.dp,end=16.dp,bottom=16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                            Text("Where to find it",color=Lime,fontSize=12.sp,fontWeight=FontWeight.SemiBold)
                            Text(article.location,fontSize=13.sp)
                            article.prerequisites.forEach {Text("Before you start: $it",fontSize=12.sp,color=Muted)}
                            article.steps.forEachIndexed {index,step ->
                                Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                    Text("${index+1}.",color=Lime,fontSize=13.sp)
                                    Text(step,fontSize=14.sp,modifier=Modifier.weight(1f))
                                }
                            }
                            article.tips.forEach {Text(it,color=Muted,fontSize=12.sp)}
                            if(article.related.isNotEmpty()) {
                                HorizontalDivider()
                                Text("Keep learning",fontSize=12.sp,color=Lime)
                                article.related.forEach {id ->
                                    val related=catalog.articles.firstOrNull {it.id==id}
                                    if(related!=null) TextButton(onClick={
                                        query="";category="All";expanded=id;jumpTo=id
                                    },contentPadding=PaddingValues(0.dp)) {Text(related.title)}
                                }
                            }
                        }
                    }
                }
                item {Text("Offline guide · v${catalog.contentVersion} · CutAgent ${catalog.appVersion}",color=Muted,fontSize=11.sp)}
            }
        } else if(error!=null) Column(Modifier.padding(16.dp)) {
            Text(error!!,color=Muted);TextButton(onClick={attempt++}) {Text("Retry")}
        } else LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))
    }
}
