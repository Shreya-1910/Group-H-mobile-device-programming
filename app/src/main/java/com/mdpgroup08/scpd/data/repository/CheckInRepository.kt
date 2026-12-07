
package com.mdpgroup08.scpd.data.repository

import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteFullException
import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import com.mdpgroup08.scpd.data.local.CheckInDao
import com.mdpgroup08.scpd.data.local.CheckInMethod
import com.mdpgroup08.scpd.data.local.CheckInRecord
import com.mdpgroup08.scpd.data.local.CheckInStatus
import com.mdpgroup08.scpd.data.model.Attendance
import java.util.concurrent.TimeUnit

sealed interface SaveCheckInResult {

    data class Saved(
        val record: CheckInRecord
    ) : SaveCheckInResult

    data object AlreadyExists : SaveCheckInResult

    data object NotLoggedIn : SaveCheckInResult

    data class Failed(
        val message: String
    ) : SaveCheckInResult
}

class CheckInRepository(
    private val dao: CheckInDao,
    private val context: Context,
    private val auth: FirebaseAuth = FirebaseAuth.getInstance()
) {

    private val sessionPrefs get() = context.getSharedPreferences(SESSION_PREFS, Context.MODE_PRIVATE)

    fun rememberAccount(accountId: String) {
        if (accountId.isNotBlank()) sessionPrefs.edit().putString(LAST_ACCOUNT, accountId).apply()
    }

    fun onAuthenticated(accountId: String, now: Long) {
        if (accountId.isBlank()) return
        sessionPrefs.edit()
            .putString(LAST_ACCOUNT, accountId)
            .putLong(LAST_SIGN_IN_AT, now)
            .remove(SESSION_EXPIRED_SINCE)
            .apply()
    }

    fun lastKnownAccountId(): String? = sessionPrefs.getString(LAST_ACCOUNT, null)

    fun markSessionExpired(now: Long) {
        if (!sessionPrefs.contains(SESSION_EXPIRED_SINCE)) {
            val lastSignIn = sessionPrefs.getLong(LAST_SIGN_IN_AT, 0L).takeIf { it > 0 } ?: now
            sessionPrefs.edit().putLong(SESSION_EXPIRED_SINCE, lastSignIn).apply()
        }
    }

    fun sessionExpiredForOver30Days(now: Long): Boolean {
        val expiredSince = sessionPrefs.getLong(SESSION_EXPIRED_SINCE, 0L)
        return expiredSince > 0 && now - expiredSince >= THIRTY_DAYS_MS
    }

    fun observeOtherAccountWaitingCount(accountId: String) = dao.observeOtherAccountWaitingCount(accountId)

    fun observeMyCheckIns(accountId: String) = dao.observeAll(accountId)

    suspend fun getMyCheckIn(eventId: String, accountId: String) = dao.getById(Attendance.idFor(eventId, accountId))

    suspend fun updateRemoteStatus(eventId: String, accountId: String, status: CheckInStatus, reason: String?) {
        dao.updateStatus(Attendance.idFor(eventId, accountId), status, reason)
    }

    /** Removes this event's local record only if it was rejected, so the student can try again. */
    suspend fun clearRejected(eventId: String, accountId: String) =
        dao.deleteIfRejected(Attendance.idFor(eventId, accountId))

    suspend fun markUploaded(eventId: String, accountId: String) {
        dao.markUploaded(Attendance.idFor(eventId, accountId), System.currentTimeMillis())
    }

    suspend fun markSyncing(eventId: String, accountId: String) {
        dao.markSyncing(Attendance.idFor(eventId, accountId))
    }

    suspend fun resetFailedForRetry(accountId: String) = dao.resetFailedForRetry(accountId)

    companion object {
        const val SESSION_PREFS = "scpd_checkin_session"
        const val LAST_ACCOUNT = "last_account_id"
        const val REAUTH_ACCOUNT = "reauth_account_id"
        const val LAST_SIGN_IN_AT = "last_sign_in_at"
        const val SESSION_EXPIRED_SINCE = "session_expired_since"
        private const val THIRTY_DAYS_MS = 30L * 24 * 60 * 60 * 1000
        private val SYNC_DEADLINE_MS =
            TimeUnit.HOURS.toMillis(72)
    }

    /**
     * Saves a check-in locally.
     *
     * This function does not require an internet connection.
     * Firebase is not contacted here.
     */
    suspend fun saveCheckInOffline(
        eventId: String,
        codeCounter: Long,
        method: CheckInMethod,
        signature: String
    ): SaveCheckInResult {

        val uid = auth.currentUser?.uid
            ?: return SaveCheckInResult.NotLoggedIn

        if (eventId.isBlank()) {
            return SaveCheckInResult.Failed(
                "Event ID cannot be empty."
            )
        }

        if (codeCounter < 0) {
            return SaveCheckInResult.Failed(
                "Invalid QR code counter."
            )
        }

        if (signature.isBlank()) {
            return SaveCheckInResult.Failed(
                "Check-in signature cannot be empty."
            )
        }

        val now = System.currentTimeMillis()
        return saveCheckInOffline(
            Attendance(
                eventId = eventId,
                studentId = uid,
                method = com.mdpgroup08.scpd.data.model.AttendanceMethod.valueOf(method.name),
                qrCounter = codeCounter,
                qrSignature = signature,
                signature = signature,
                submittedAt = now,
                online = false
            )
        )
    }

    /** Save the full signed check-in locally before any network request. */
    suspend fun saveCheckInOffline(
        checkIn: Attendance,
        syncDeadlineAt: Long? = null,
        eventTitle: String = "Event",
        accountId: String? = null,
        sessionExpiredOver30Days: Boolean = false
    ): SaveCheckInResult {
        val uid = accountId ?: auth.currentUser?.uid ?: lastKnownAccountId() ?: return SaveCheckInResult.NotLoggedIn
        if (auth.currentUser?.uid != null && auth.currentUser?.uid != uid) {
            return SaveCheckInResult.Failed("These check-ins belong to a different account. Sign in to that account to sync them.")
        }
        if (checkIn.eventId.isBlank() || checkIn.signature.isNullOrBlank()) {
            return SaveCheckInResult.Failed("The signed check-in is incomplete.")
        }
        val now = checkIn.submittedAt.takeIf { it > 0 } ?: System.currentTimeMillis()

        val record = CheckInRecord(
            id = Attendance.idFor(checkIn.eventId, uid),

            // Firebase UID identifies the account.
            accountId = uid,
            studentId = uid,

            eventId = checkIn.eventId,
            eventTitle = eventTitle,
            codeCounter = checkIn.qrCounter ?: 0L,

            scannedAtLocal = now,

            method = CheckInMethod.valueOf(checkIn.method.name),
            clubId = checkIn.clubId,
            studentName = checkIn.studentName,
            deviceId = checkIn.deviceId,
            sixDigits = checkIn.sixDigits,
            qrSignature = checkIn.qrSignature,
            onlineAtScan = checkIn.online,
            submittedAt = now,
            keyId = checkIn.keyId,
            status = CheckInStatus.PENDING,

            reason = null,
            signature = checkIn.signature,
            sessionExpiredOver30Days = sessionExpiredOver30Days,

            attemptCount = 0,
            lastAttemptAt = null,

            // Existing booking policy uses a 72-hour
            // check-in deadline.
            syncDeadlineAt = syncDeadlineAt ?: (now + SYNC_DEADLINE_MS),

            createdAt = now
        )

        return try {
            dao.insert(record)
            rememberAccount(uid)

            SaveCheckInResult.Saved(record)

        } catch (e: SQLiteConstraintException) {

            // Unique accountId + eventId index prevents
            // duplicate check-ins.
            SaveCheckInResult.AlreadyExists

        } catch (e: SQLiteFullException) {
            SaveCheckInResult.Failed("Not saved: your phone storage is full. Free up space and scan again.")

        } catch (e: Exception) {
            val failureText = generateSequence(e as Throwable?) { it.cause }
                .mapNotNull { it.message }
                .joinToString(" ")
            if (failureText.contains("disk", ignoreCase = true) || failureText.contains("full", ignoreCase = true)) {
                SaveCheckInResult.Failed("Not saved: your phone storage is full. Free up space and scan again.")
            } else SaveCheckInResult.Failed(e.message ?: "Unable to save check-in.")
        }
    }

}
