package io.github.ns2pro.protocol

/** Single connection. The IPC thread independently expires held input, even
 * if the BLE dispatcher stops running. A revoked bridge cannot be reused. */
class OutputGate {
    private var authorized = true
    private var updated = 0L
    private var current: Pad? = null

    @Synchronized fun update(pad: Pad?, time: Long): Boolean {
        if (!authorized || time < updated) return false
        updated = time
        val changed = current != pad || pad == null
        current = pad
        return changed
    }

    @Synchronized fun revoke() {
        authorized = false
        current = null
    }

    @Synchronized fun available(time: Long) = authorized && current != null && time - updated in 0..1000

    @Synchronized fun outgoing(queued: Pad, time: Long): Pad =
        if (available(time)) queued else Pad()
}
