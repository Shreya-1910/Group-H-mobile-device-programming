package com.mdpgroup08.scpd.data.attendance

import com.mdpgroup08.scpd.data.attendance.CheckInVerifier.Attempt
import com.mdpgroup08.scpd.data.attendance.CheckInVerifier.Context
import com.mdpgroup08.scpd.data.attendance.CheckInVerifier.Proof
import com.mdpgroup08.scpd.data.attendance.CheckInVerifier.Reason
import com.mdpgroup08.scpd.data.attendance.CheckInVerifier.Result
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom

/** Unit tests for offline check-in and late sync (R4). */
class OfflineCheckInTest {

    private val secret = CheckInCodes.newSecret(SecureRandom(byteArrayOf(4, 5, 6)))
    private val eventId = "event1"
    private val hour = 60 * 60 * 1000L
    private val start = 1_800_000_000_000L
    private val end = start + 2 * hour
    private val scannedAt = CheckInCodes.counterAt(start + 30 * 60 * 1000L)
    private val deadline = end + 72 * hour

    private fun ctx(
        now: Long,
        log: Set<Long>? = setOf(scannedAt),
        cancelled: Boolean = false,
        already: Boolean = false,
        signature: CheckInSigner.Check = CheckInSigner.Check.VALID,
        sessionExpired: Boolean = false
    ) = Context(eventId, secret, start, end, cancelled, now, log, true, already, false, signature, sessionExpired)

    private fun offlineQr(counter: Long = scannedAt) =
        Attempt(eventId, "s1", "d1", Proof.Qr(eventId, counter, CheckInCodes.signature(secret, eventId, counter)), online = false)

    // --- 72-hour sync deadline (R4-S5) ---

    @Test fun `sync deadline is 72 hours after the event ends`() {
        assertEquals(deadline, CheckInWindow.syncDeadline(end))
    }

    @Test fun `offline scan synced exactly at the deadline still counts`() {
        assertEquals(Result.Verified(scannedAt), CheckInVerifier.verify(offlineQr(), ctx(now = deadline)))
    }

    @Test fun `offline scan synced one millisecond late is rejected`() {
        assertEquals(Result.Rejected(Reason.SYNCED_TOO_LATE), CheckInVerifier.verify(offlineQr(), ctx(now = deadline + 1)))
    }

    @Test fun `an on-time scan synced two days later still counts`() {      // R4-S3
        assertEquals(Result.Verified(scannedAt), CheckInVerifier.verify(offlineQr(), ctx(now = end + 48 * hour)))
    }

    @Test fun `an online check-in is never judged by the sync deadline`() {
        val online = offlineQr().copy(online = true)
        assertEquals(Result.Rejected(Reason.EXPIRED), CheckInVerifier.verify(online, ctx(now = deadline + 1)))
    }

    @Test fun `a late record cannot be retried, only appealed`() {
        assertTrue(ReviewRules.isFinalRejection("REJECTED", Reason.SYNCED_TOO_LATE.nextStep))
    }

    // --- The signed counter decides, not the phone clock (R4-S7, R4-S16) ---

    @Test fun `offline scan of a code from before the event is not open`() {
        val beforeStart = CheckInCodes.counterAt(start) - 10
        assertEquals(
            Result.Rejected(Reason.NOT_OPEN),
            CheckInVerifier.verify(offlineQr(beforeStart), ctx(now = end + hour, log = setOf(beforeStart)))
        )
    }

    @Test fun `a code shown when the event starts mid-window still counts`() {
        val oddStart = start + 5_000                    // event starts 5 s into a 15 s code window
        assertTrue(CheckInWindow.counterInside(CheckInCodes.counterAt(oddStart), oddStart, end))
    }

    @Test fun `a code shown after check-in closes is outside`() {
        val afterClose = CheckInCodes.counterAt(CheckInWindow.closesAt(end)) + 1
        assertFalse(CheckInWindow.counterInside(afterClose, start, end))
    }

    // --- Order of checks for synced records (R4-S5, R4-S6, R4-S17) ---

    @Test fun `a cancelled event rejects a synced record even before the deadline check`() {
        assertEquals(
            Result.Rejected(Reason.EVENT_CANCELLED),
            CheckInVerifier.verify(offlineQr(), ctx(now = deadline + hour, cancelled = true))
        )
    }

    @Test fun `an edited offline record is rejected as tampered even if late`() {
        assertEquals(
            Result.Rejected(Reason.TAMPERED),
            CheckInVerifier.verify(offlineQr(), ctx(now = deadline + hour, signature = CheckInSigner.Check.TAMPERED))
        )
    }

    @Test fun `syncing the same offline check-in twice is a duplicate`() {
        assertEquals(
            Result.Rejected(Reason.ALREADY_CHECKED_IN),
            CheckInVerifier.verify(offlineQr(), ctx(now = end + hour, already = true))
        )
    }

    @Test fun `sign-in expired over 30 days goes to the admin for review`() {
        assertEquals(
            Result.NeedsReview(Reason.SESSION_EXPIRED, scannedAt),
            CheckInVerifier.verify(offlineQr(), ctx(now = end + hour, sessionExpired = true))
        )
    }
}
