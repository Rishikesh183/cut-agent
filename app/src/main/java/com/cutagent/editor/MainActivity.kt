package com.cutagent.editor

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.cutagent.editor.ui.CutAgentApp

/** The file another app asked to open, or null. Relaunching from Recents repeats the old intent, so that is ignored. */
internal fun openedFile(intent: Intent?): Uri? = intent
    ?.takeIf {it.action==Intent.ACTION_VIEW && it.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY==0}
    ?.data?.takeIf {it.scheme==ContentResolver.SCHEME_CONTENT}

/** Browsers and chat apps name the zip type differently. */
internal fun isProjectFile(mime: String?)=mime in setOf("application/zip","application/x-zip-compressed","application/x-zip")

class MainActivity: ComponentActivity() {
    private val vm: EditorViewModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { CutAgentApp(vm) }
        // A recreated activity still holds the intent it already handled.
        if(savedInstanceState==null) handle(intent)
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }
    private fun handle(intent: Intent?) {
        val link=intent?.dataString
        if(intent?.action==Intent.ACTION_VIEW && link!=null && intent.scheme=="cutagent") {
            if(intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY==0) vm.offerInvite(link)
            return
        }
        val uri=openedFile(intent) ?: return
        val mime=intent?.type ?: runCatching {contentResolver.getType(uri)}.getOrNull()
        if(isProjectFile(mime)) vm.openProjectFile(uri) else vm.createFromVideo(uri)
    }
}
