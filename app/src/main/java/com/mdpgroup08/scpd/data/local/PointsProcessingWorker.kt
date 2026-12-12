package com.mdpgroup08.scpd.data.local

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.mdpgroup08.scpd.ScpdApplication
import com.mdpgroup08.scpd.data.model.EventStatus
import com.mdpgroup08.scpd.data.model.UserRole
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/** Device-side, best-effort processor run by an authorized club account, independent of student Points UI. */
class PointsProcessingWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as? ScpdApplication)?.container ?: return Result.failure()
        return try {
            if (container.authRepository.currentUserRole() != UserRole.CLUB) return Result.success()
            val clubId = container.authRepository.currentClubId().orEmpty()
            if (clubId.isBlank()) return Result.success()
            val now = System.currentTimeMillis()
            val events = container.eventRepository.getClubEvents(clubId).first()
                .filter { it.status == EventStatus.APPROVED && it.endTime > 0 && it.endTime <= now }
            for (event in events) {
                val verified = container.attendanceRepository
                    .observeEventCheckIns(event.id, clubId).first()
                    .filter { it.status.name == "VERIFIED" }
                for (checkIn in verified) {
                    container.pointsRepository.processEligibleAttendance(event.id, checkIn.studentId)
                }
            }
            Result.success()
        } catch (e: Exception) {
            android.util.Log.e("PointsProcessingWorker", "R5 points processing failed; WorkManager will retry.", e)
            Result.retry()
        }
    }
}

object PointsProcessingScheduler {
    fun start(context: Context) {
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val immediate = OneTimeWorkRequestBuilder<PointsProcessingWorker>()
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            "r5_shared_points_processing_on_club_open",
            ExistingWorkPolicy.KEEP,
            immediate
        )
        val request = PeriodicWorkRequestBuilder<PointsProcessingWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            "r5_shared_points_processing",
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }
}
