package com.cutagent.editor.model

import kotlinx.serialization.json.*

/** An immutable inspector edit. Merge only changed fields, preserving later unrelated edits. */
data class AutoEditPatch(private val before: Project,private val after: Project) {
    private val beforeJson by lazy {projectJson.encodeToJsonElement(before)}
    private val afterJson by lazy {projectJson.encodeToJsonElement(after)}
    val empty=before==after
    fun apply(current: Project): Project=projectJson.decodeFromJsonElement(
        merge(beforeJson,afterJson,projectJson.encodeToJsonElement(current)))

    private fun merge(old: JsonElement,next: JsonElement,current: JsonElement): JsonElement {
        if(old==next) return current
        if(current==old || current==next) return next
        if(old is JsonObject && next is JsonObject && current is JsonObject) {
            return JsonObject(current.toMutableMap().also {result ->
                (old.keys+next.keys).forEach {key ->
                    val a=old[key] ?: JsonNull;val b=next[key] ?: JsonNull
                    if(a!=b) result[key]=merge(a,b,current[key] ?: JsonNull)
                }
            })
        }
        if(old is JsonArray && next is JsonArray && current is JsonArray &&
            (old+next+current).all {it is JsonObject && "id" in it}) {
            fun id(e: JsonElement)=e.jsonObject.getValue("id").jsonPrimitive.content
            val a=old.associateBy(::id);val b=next.associateBy(::id)
            val result=current.mapNotNull {entry ->
                val key=id(entry);val prior=a[key];val updated=b[key]
                when {prior==null || prior==updated ->entry
                    updated==null -> {require(entry==prior) {"This layer changed. Reopen its controls."};null}
                    else ->merge(prior,updated,entry)}
            }.toMutableList()
            next.filter {id(it) !in a && current.none {c ->id(c)==id(it)}}.forEach {result+=it}
            return JsonArray(result)
        }
        error("This setting changed. Reopen its controls.")
    }
}
