package io.github.ns2pro.protocol

// One physical press between two fresh, fully released reports. Chords and
// special buttons disarm the entire press, including the last held key.
class ButtonCapture(val slot: String, private val start: Long, private val save: (Target) -> Unit) {
    private var armed = false
    private var candidate = Target.NONE
    private var cancelledAt: Long? = null

    fun cancel(at: Long) { if (cancelledAt == null) cancelledAt = at }
    fun observe(raw: Int, at: Long): Boolean {
        if (at < start) return false
        if (at - start >= 12000) cancel(at)
        val cancel = cancelledAt
        if (cancel != null) return at >= cancel && raw == 0
        if (raw == 0) {
            armed = true
            if (candidate == Target.NONE) return false
            save(candidate)
            return true
        }
        if (!armed) return false
        val key = Target.entries.firstOrNull { it.raw == raw }
        if (key == null || (candidate != Target.NONE && candidate != key)) {
            armed = false
            candidate = Target.NONE
        } else candidate = key
        return false
    }
}
