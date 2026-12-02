package com.cutagent.editor.model

/** Keep at most one redraw in flight; new input replaces the pending state. */
class FrameRefreshGate {
    private var inFlight=false
    private var dirty=false
    @Synchronized fun request(): Boolean {
        if(inFlight) {dirty=true;return false}
        inFlight=true;dirty=false;return true
    }
    @Synchronized fun completed(): Boolean {
        val again=dirty;inFlight=false;dirty=false;return again
    }
    @Synchronized fun reset() {inFlight=false;dirty=false}
}
