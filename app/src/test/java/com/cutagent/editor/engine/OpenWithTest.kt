package com.cutagent.editor.engine

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.cutagent.editor.isProjectFile
import com.cutagent.editor.openedFile
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
class OpenWithTest {
    private val video=Uri.parse("content://downloads/my_downloads/7")
    private fun view(uri: Uri,mime: String)=Intent(Intent.ACTION_VIEW).setDataAndType(uri,mime)
    private fun offered(intent: Intent)=ApplicationProvider.getApplicationContext<Context>().let {context ->
        context.packageManager.queryIntentActivities(intent.addCategory(Intent.CATEGORY_DEFAULT),0)
            .any {it.activityInfo.packageName==context.packageName}
    }

    @Test fun videosOfferCutAgent() {
        for(mime in listOf("video/mp4","video/quicktime","video/x-matroska")) assertTrue(mime,offered(view(video,mime)))
    }
    @Test fun projectFilesAndInvitesOfferCutAgent() {
        for(mime in listOf("application/zip","application/x-zip-compressed")) {assertTrue(mime,offered(view(video,mime)));assertTrue(isProjectFile(mime))}
        assertFalse(isProjectFile("video/mp4"));assertFalse(isProjectFile(null))
        assertTrue(offered(Intent(Intent.ACTION_VIEW,Uri.parse("cutagent://join?link=x"))))
    }
    @Test fun otherFilesDoNot() {
        for(mime in listOf("application/pdf","image/jpeg","audio/mpeg")) assertFalse(mime,offered(view(video,mime)))
    }
    @Test fun onlyAFreshViewOfSharedContentOpens() {
        assertEquals(video,openedFile(view(video,"video/mp4")))
        assertNull(openedFile(null))
        assertNull(openedFile(Intent(Intent.ACTION_MAIN)))
        assertNull(openedFile(view(Uri.parse("file:///data/data/com.cutagent.editor/files/x"),"video/mp4")))
        assertNull(openedFile(view(video,"video/mp4").addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)))
    }
}
