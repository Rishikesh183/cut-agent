package com.cutagent.editor.engine

import androidx.media3.common.PlaybackException

/** One automatic renderer restart per project session. A successful first frame is not a
 * reset: an error at the same later clip must not cause an endless rebuild loop. */
@androidx.annotation.OptIn(markerClass=[androidx.media3.common.util.UnstableApi::class])
internal class PreviewRecovery {
    private var attempted=false
    fun reset() {attempted=false}
    fun retry(error: PlaybackException): Boolean {
        if(attempted || (error.errorCode!=PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED &&
                !PreviewPipeline.graphicsAllocationFailure(error))) return false
        attempted=true
        return true
    }
}
