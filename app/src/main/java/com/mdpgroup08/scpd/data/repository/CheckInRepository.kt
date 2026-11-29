
package com.mdpgroup08.scpd.data.repository

import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteFullException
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
    private val auth: FirebaseAuth = FirebaseAuth.getInstance()
) {

    fun observeMyCheckIns(accountId: String) = dao.observeAll(accountId)

    suspend fun getMyCheckIn(eventId: String, accountId: String) = dao.getById(Attendance.idFor(eventId, accountId))

    suspend fun updateRemoteStatus(eventId: String, accountId: String, status: CheckInStatus, reason: String?) {
        dao.updateStatus(Attendance.idFor(eventId, accountId), status, reason)
    }

    suspend fun markUploaded(eventId: String, accountId: String) {
        dao.markUploaded(Attendance.idFor(eventId, accountId), System.currentTimeMillis())
    }

    suspend fun markSyncing(eventId: String, accountId: String) {
        dao.markSyncing(Attendance.idFor(eventId, accountId))
    }

    suspend fun resetFailedForRetry(accountId: String) = dao.resetFailedForRetry(accountId)

    companion object {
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
        eventTitle: String = "Event"
    ): SaveCheckInResult {
        val uid = auth.currentUser?.uid ?: return SaveCheckInResult.NotLoggedIn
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

            attemptCount = 0,
            lastAttemptAt = null,

            // Existing booking policy uses a 72-hour
            // check-in deadline.
            syncDeadlineAt = syncDeadlineAt ?: (now + SYNC_DEADLINE_MS),

            createdAt = now
        )

        return try {
            dao.insert(record)

            SaveCheckInResult.Saved(record)

        } catch (e: SQLiteConstraintException) {

            // Unique accountId + eventId index prevents
            // duplicate check-ins.
            SaveCheckInResult.AlreadyExists

        } catch (e: SQLiteFullException) {
            SaveCheckInResult.Failed("Not saved: your phone storage is full. Free up space and scan again.")

        } catch (e: Exception) {

            SaveCheckInResult.Failed(
                e.message ?: "Unable to save check-in."
            )
        }
    }
}
