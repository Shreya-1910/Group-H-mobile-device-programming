package com.mdpgroup08.scpd.data.local

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.google.firebase.auth.FirebaseAuth
import com.mdpgroup08.scpd.ScpdApplication
import com.mdpgroup08.scpd.data.model.Attendance
import com.mdpgroup08.scpd.data.model.AttendanceMethod
import java.util.concurrent.TimeUnit

/** Durable uploader for Room records; WorkManager resumes it after app or device restarts. */
class CheckInSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as? ScpdApplication)?.container ?: return Result.failure()
        val accountId = FirebaseAuth.getInstance().currentUser?.uid ?: return Result.retry()
        val dao = container.checkInDao
        val pending = dao.getNotUploaded(accountId)
        if (pending.isEmpty()) return Result.success()
        var retryNeeded = false
        var slowRetryNeeded = false

        for (record in pending) {
            if (System.currentTimeMillis() > record.syncDeadlineAt) {
                dao.updateStatus(record.id, CheckInStatus.REJECTED, "Synced too late")
                dao.markUploaded(record.id, System.currentTimeMillis())
                continue
            }
            try {
                dao.recordAttempt(record.id, System.currentTimeMillis())
                dao.markSyncing(record.id)
                container.attendanceRepository.uploadCheckIn(
                    Attendance(
                        eventId = record.eventId,
                        clubId = record.clubId,
                        studentId = record.studentId,
                        studentName = record.studentName,
                        deviceId = record.deviceId,
                        method = AttendanceMethod.valueOf(record.method.name),
                        sixDigits = record.sixDigits,
                        qrCounter = record.codeCounter,
                        qrSignature = record.qrSignature,
                        online = record.onlineAtScan,
                        submittedAt = record.submittedAt,
                        signature = record.signature,
                        keyId = record.keyId
                    )
                )
                dao.markUploaded(record.id, System.currentTimeMillis())
            } catch (e: Exception) {
                android.util.Log.w("SCPD-Sync", "Offline check-in upload failed", e)
                val attempts = record.attemptCount + 1
                if (attempts >= MAX_FAST_ATTEMPTS) {
                    dao.markCouldntSync(record.id, "Couldn't sync. We'll keep trying; tap Retry if needed.")
                    slowRetryNeeded = true
                    continue
                }
                dao.updateStatus(record.id, CheckInStatus.PENDING, "Upload attempt $attempts failed. Retrying automatically.")
                retryNeeded = true
            }
        }
        if (slowRetryNeeded) CheckInSyncScheduler.enqueue(applicationContext, RETRY_HOURS, appendAfterCurrent = true)
        if (retryNeeded) return Result.retry()
        return Result.success()
    }

    companion object {
        private const val MAX_FAST_ATTEMPTS = 5
        private const val RETRY_HOURS = 6L
    }
}
