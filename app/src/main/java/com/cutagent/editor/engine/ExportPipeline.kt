@file:Suppress("UnstableApiUsage")
package com.cutagent.editor.engine

import android.content.Context
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.transformer.DefaultAssetLoaderFactory
import androidx.media3.transformer.ExportException

@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class])
object ExportPipeline {
    fun assetLoaderFactory(context: Context)=DefaultAssetLoaderFactory(context,
        DataSourceBitmapLoader.Builder(context).setMaximumOutputDimension(1448).build())

    fun errorMessage(error: Throwable): String {
        val seen=mutableSetOf<Throwable>()
        var cause=error
        while(seen.add(cause)) {
            val next=cause.cause ?: break
            if(next in seen) break
            cause=next
        }
        val detail=cause.message?.takeIf {it.isNotBlank()} ?: cause.javaClass.simpleName
        val code=(error as? ExportException)?.let {
            // Media3 1.11 omits its UNSPECIFIED constant from the name lookup.
            val name=if(it.errorCode==ExportException.ERROR_CODE_UNSPECIFIED) "ERROR_CODE_UNSPECIFIED"
                else it.errorCodeName.takeUnless {name ->name=="invalid error code"} ?: "Export error"
            "$name · ${it.errorCode}"
        }
        return "Export: $detail"+(code?.let {" ($it)"} ?: "")
    }
}
