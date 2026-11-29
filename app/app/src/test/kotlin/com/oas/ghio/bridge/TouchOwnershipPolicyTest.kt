package com.oas.ghio.bridge

import com.oas.ghio.bridge.TouchOwnershipPolicy.Owner
import org.junit.Assert.*
import org.junit.Test

/**
 * 验证完整手势互斥、旧凭据拒绝及租约清理隔离。
 *
 * Verifies whole-gesture exclusion, stale frame rejection, and lease-scoped cleanup.
 */
class TouchOwnershipPolicyTest {
    private fun policy() = TouchOwnershipPolicy("host-a").apply { resetDisplay(7) }

    @Test fun scriptExcludesManualAndNativeInput() {
        val policy = policy()
        val lease = policy.acquire(Owner.SCRIPT)!!
        assertNull(policy.acquire(Owner.PREVIEW))
        assertNull(policy.acquire(Owner.NATIVE))
        assertTrue(policy.owns(lease.token))
    }

    @Test fun manualInputExcludesScriptAndCapture() {
        val policy = policy()
        policy.acquire(Owner.PREVIEW)
        assertNull(policy.acquire(Owner.SCRIPT))
        assertNull(policy.captureStamp())
    }

    @Test fun completedManualGestureInvalidatesEarlierImage() {
        val policy = policy()
        val before = policy.stamp()
        val lease = policy.acquire(Owner.PREVIEW)!!
        policy.release(lease.token, 30)
        assertNotEquals(before, policy.stamp())
        assertFalse(policy.validateFrame(before, 31))
    }

    @Test fun oldPixelsCannotReceiveNewCredential() {
        val policy = policy()
        val lease = policy.acquire(Owner.PREVIEW)!!
        policy.release(lease.token, 30)
        val after = policy.captureStamp()!!
        assertFalse(policy.validateFrame(after, 30))
        assertTrue(policy.validateFrame(after, 31))
    }

    @Test fun touchDuringCopyInvalidatesCopiedPixels() {
        val policy = policy()
        val before = policy.captureStamp()!!
        val lease = policy.acquire(Owner.PREVIEW)!!
        policy.release(lease.token, 30)
        assertFalse(policy.validateFrame(before, 31))
    }

    @Test fun staleCleanupCannotReleaseNewGesture() {
        val policy = policy()
        val old = policy.acquire(Owner.SCRIPT)!!
        policy.release(old.token, 30)
        val current = policy.acquire(Owner.PREVIEW)!!
        assertFalse(policy.release(old.token, 31))
        assertTrue(policy.owns(current.token))
    }

    @Test fun displayRebuildInvalidatesLeaseAndCredential() {
        val policy = policy()
        val before = policy.stamp()
        val lease = policy.acquire(Owner.SCRIPT)!!
        policy.resetDisplay(8)
        assertFalse(policy.owns(lease.token))
        assertNotEquals(before, policy.stamp())
    }

    @Test fun hostRestartInvalidatesCredential() {
        assertNotEquals(policy().stamp(), TouchOwnershipPolicy("host-b").apply { resetDisplay(7) }.stamp())
    }

    @Test fun scriptCompletionDoesNotInvalidateRecognition() {
        val policy = policy()
        val before = policy.stamp()
        val lease = policy.acquire(Owner.SCRIPT)!!
        policy.release(lease.token, 30)
        assertEquals(before, policy.stamp())
    }

    @Test fun refusedManualGestureDoesNotInvalidateImage() {
        val policy = policy()
        policy.acquire(Owner.SCRIPT)
        val before = policy.stamp()
        assertNull(policy.acquire(Owner.PREVIEW))
        assertEquals(before, policy.stamp())
    }
}
