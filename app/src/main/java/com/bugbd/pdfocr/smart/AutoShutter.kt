package com.bugbd.pdfocr.smart

/**
 * Decides when automatic capture may fire: once per page. After a picture it stays off until the user
 * agrees to continue, so the same page is never photographed twice.
 */
class AutoShutter(private val steadyFrames: Int = 25) {
    /** True from a picture until the user continues. */
    var waiting = false
        private set
    private var last: List<Float>? = null
    private var held = 0

    /** A page is in view and has been still long enough to be worth saying so. */
    val holding get() = !waiting && held >= steadyFrames / 5

    /** One preview frame. True when a picture should be taken now. */
    fun frame(found: List<Float>?): Boolean {
        if (waiting) return false
        val previous = last
        last = found
        held = if (found != null && previous != null && Detect.steady(previous, found)) held + 1 else 0
        return held >= steadyFrames
    }

    fun captured() {
        waiting = true
        held = 0
    }

    fun next() {
        waiting = false
        last = null
        held = 0
    }
}
