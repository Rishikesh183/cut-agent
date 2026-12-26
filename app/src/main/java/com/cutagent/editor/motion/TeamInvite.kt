package com.cutagent.editor.motion

import java.net.URI
import java.net.URLDecoder

/** The link the PC prints for an editor: https://pc.tailnet.ts.net/join#n=Ravi&t=token. The join page passes it on as
 * cutagent://join?link=..., and it can also be pasted into the server settings. */
object TeamInvite {
    fun parse(text: String): MotionConfig? {
        val uri=runCatching {URI(text.trim())}.getOrNull() ?: return null
        if(uri.scheme=="cutagent") {
            if(uri.host!="join") return null
            val link=fields(uri.rawQuery)["link"] ?: return null
            return if(link.startsWith("https://")) parse(link) else null
        }
        if(uri.scheme!="https" || uri.path!="/join") return null
        val fields=fields(uri.rawFragment)
        val token=fields["t"]?.takeIf {it.length in 20..512 && it.none(Char::isWhitespace)} ?: return null
        val name=fields["n"]?.trim()?.takeIf {it.length in 1..30 && it.none(Char::isISOControl)} ?: return null
        return runCatching {MotionConfig(MotionConfig.base("https://${uri.rawAuthority}"),token,name)}.getOrNull()
    }
    private fun fields(raw: String?): Map<String,String> =raw.orEmpty().split('&').filter {'=' in it}
        .associate {it.substringBefore('=') to runCatching {URLDecoder.decode(it.substringAfter('=').replace("+","%2B"),"UTF-8")}.getOrDefault("")}
}
