package com.oas.ghio.bridge

/**
 * 完整手势的所有权与图像凭据。调用方必须在共享输入锁内访问。
 *
 * Owns complete gestures and image credentials. Callers must hold the shared input lock.
 */
class TouchOwnershipPolicy(private val incarnation: String) {
    enum class Owner { SCRIPT, PREVIEW, NATIVE }
    data class Lease(val token: Long, val owner: Owner)

    var active: Lease? = null
        private set
    var epoch: Long = 0
        private set
    private var serial = 0L
    private var display = -1
    private var generation = 0L
    private var minimumFrame = -1L

    fun resetDisplay(displayId: Int) {
        if (display == displayId) return
        display = displayId
        generation++
        active = null
        epoch++
        minimumFrame = -1
    }

    fun stamp(): String = "$incarnation:$generation:$display:$epoch"

    fun acquire(owner: Owner): Lease? {
        if (active != null) return null
        val lease = Lease(++serial, owner)
        active = lease
        if (owner != Owner.SCRIPT) epoch++
        return lease
    }

    fun owns(token: Long): Boolean = active?.token == token

    fun release(token: Long, frame: Long): Boolean {
        val lease = active ?: return false
        if (lease.token != token) return false
        active = null
        if (lease.owner != Owner.SCRIPT) {
            epoch++
            minimumFrame = frame
        }
        return true
    }

    fun captureStamp(): String? =
        if (active?.owner in listOf(Owner.PREVIEW, Owner.NATIVE)) null else stamp()

    fun validateFrame(before: String, frame: Long): Boolean =
        captureStamp() == before && frame > minimumFrame
}
