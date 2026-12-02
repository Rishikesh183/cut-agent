package com.cutagent.editor.engine

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Batch drag positions on the main thread while Media3 prepares preview frames. */
internal class PreviewScrub(
    private val scope: CoroutineScope,
    private val setScrubbingMode: (Boolean) -> Unit,
    private val seek: (Long) -> Unit,
) {
    private var owner: Any? = null
    private var pendingSeek: Job? = null
    private var targetMs = 0L
    private var sentMs: Long? = null
    val active: Boolean get() = owner != null

    fun move(owner: Any, positionMs: Long) {
        if (this.owner !== owner) {
            interrupt()
            this.owner = owner
            setScrubbingMode(true)
        }
        targetMs = positionMs
        if (pendingSeek != null || targetMs == sentMs) return
        pendingSeek = scope.launch {
            // Give a fast gesture time to settle on a useful first target.
            delay(60)
            pendingSeek = null
            sendLatest()
        }
    }

    fun finish(owner: Any) {
        if (this.owner !== owner) return
        // Media3 drains its latest queued seek when scrubbing mode is disabled.
        sendLatest()
        interrupt()
    }

    fun interrupt() {
        if (!active) return
        discard()
        setScrubbingMode(false)
    }

    /** Called when the underlying player is about to be released. */
    fun discard() {
        pendingSeek?.cancel()
        pendingSeek = null
        owner = null
        sentMs = null
    }

    private fun sendLatest() {
        if (targetMs == sentMs) return
        sentMs = targetMs
        seek(targetMs)
    }
}
