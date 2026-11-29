package com.oas.ghio.remote.internal

import android.os.IBinder
import android.os.SystemClock
import com.oas.ghio.bridge.InputControlUtils
import com.oas.ghio.third.Ln
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 预览 Binder 会话与手势生命周期，拒绝关闭会话和旧手势的迟到事件。
 *
 * Tracks preview Binder sessions and gestures, rejecting closed sessions and late gestures.
 */
object PreviewTouchSessions {
    private const val IDLE_TIMEOUT_MS = 60_000L
    private data class Session(
        val binder: IBinder,
        val death: IBinder.DeathRecipient,
        var gesture: Long = 0,
        var ended: Boolean = true,
        var lease: Long = 0,
        var display: Int = -1,
        var lastActivity: Long = SystemClock.uptimeMillis(),
    )
    private val sessions = mutableMapOf<String, Session>()
    private val reaper = Executors.newSingleThreadScheduledExecutor { work ->
        Thread(work, "preview-touch-expiry").apply { isDaemon = true }
    }

    init {
        reaper.scheduleWithFixedDelay({
            runCatching { expire() }.onFailure { Ln.w("PreviewTouchSessions: expiry failed", it) }
        }, 1, 1, TimeUnit.SECONDS)
    }

    @Synchronized
    fun open(binder: IBinder): String {
        val id = UUID.randomUUID().toString()
        val death = IBinder.DeathRecipient { close(id) }
        binder.linkToDeath(death, 0)
        sessions[id] = Session(binder, death)
        // 注册期间发生死亡时，回调会等待当前锁；存储后仍需核验。
        if (!binder.isBinderAlive) close(id)
        return id
    }

    @Synchronized
    fun close(id: String) {
        val session = sessions.remove(id) ?: return
        try {
            finish(session)
        } finally {
            runCatching { session.binder.unlinkToDeath(session.death, 0) }
        }
    }

    @Synchronized
    fun event(id: String, gesture: Long, action: Int, x: Int, y: Int) {
        val session = sessions[id] ?: return
        if (gesture <= 0 || action !in 0..3) return
        if (action == 0) {
            if (gesture <= session.gesture) return
            finish(session)
            session.gesture = gesture
            session.ended = false
            session.display = VirtualDisplayManager.getDisplayId()
            session.lease = if (session.display >= 0) InputControlUtils.beginPreview() else 0L
            if (session.lease == 0L) {
                Ln.i("PreviewTouchSessions: suppressed session=$id gesture=$gesture display=${session.display}")
            }
        } else if (gesture != session.gesture || session.ended) {
            return
        }
        session.lastActivity = SystemClock.uptimeMillis()
        // lease 为零代表本次手动手势整段被拒，直到对应 UP/CANCEL 才结束。
        if (session.lease == 0L) {
            if (action == 1 || action == 3) session.ended = true
            return
        }
        try {
            val accepted = when (action) {
                0 -> InputControlUtils.downOwned(session.lease, x, y, 0, session.display)
                2 -> InputControlUtils.moveOwned(session.lease, x, y, 0, session.display)
                1 -> InputControlUtils.upOwned(session.lease, x, y, 0, session.display)
                else -> true
            }
            if (!accepted || action == 1 || action == 3) finish(session)
        } catch (error: Throwable) {
            runCatching { finish(session) }
            if (error is OutOfMemoryError) throw error
            Ln.w("PreviewTouchSessions: touch failed gesture=$gesture action=$action", error)
        }
    }

    private fun finish(session: Session) {
        val lease = session.lease
        session.lease = 0
        session.ended = true
        if (lease != 0L) InputControlUtils.finishTouch(lease, session.display)
    }

    @Synchronized
    private fun expire() {
        val now = SystemClock.uptimeMillis()
        sessions.values.filter { !it.ended && now - it.lastActivity >= IDLE_TIMEOUT_MS }.forEach {
            Ln.w("PreviewTouchSessions: expired gesture=${it.gesture}")
            finish(it)
        }
    }
}
