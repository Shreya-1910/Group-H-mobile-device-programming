package com.mdpgroup08.scpd.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CheckInDao {

    // Prevent duplicate check-ins for the same account and event.
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(record: CheckInRecord)

    @Query("SELECT * FROM check_in_records WHERE id = :id")
    suspend fun getById(id: String): CheckInRecord?

    // Observe records belonging only to the current account.
    @Query("""
        SELECT * FROM check_in_records
        WHERE accountId = :accountId
        ORDER BY createdAt DESC
    """)
    fun observeAll(accountId: String): Flow<List<CheckInRecord>>

    // Retrieve records awaiting upload.
    @Query("""
        SELECT * FROM check_in_records
        WHERE accountId = :accountId
        AND status = 'PENDING'
    """)
    suspend fun getPending(accountId: String): List<CheckInRecord>

    @Query("SELECT * FROM check_in_records WHERE accountId = :accountId AND uploadedAt IS NULL AND status IN ('PENDING', 'SYNCING', 'COULDNT_SYNC') ORDER BY createdAt")
    suspend fun getNotUploaded(accountId: String): List<CheckInRecord>

    @Query("SELECT DISTINCT accountId FROM check_in_records WHERE uploadedAt IS NULL AND status IN ('PENDING', 'SYNCING', 'COULDNT_SYNC')")
    suspend fun getPendingAccountIds(): List<String>

    @Query("SELECT COUNT(*) FROM check_in_records WHERE accountId != :accountId AND uploadedAt IS NULL AND status IN ('PENDING', 'SYNCING', 'COULDNT_SYNC')")
    fun observeOtherAccountWaitingCount(accountId: String): Flow<Int>

    @Query("UPDATE check_in_records SET attemptCount = attemptCount + 1, lastAttemptAt = :attemptedAt WHERE id = :id")
    suspend fun recordAttempt(id: String, attemptedAt: Long)

    @Query("UPDATE check_in_records SET status = 'SYNCING' WHERE id = :id")
    suspend fun markSyncing(id: String)

    @Query("UPDATE check_in_records SET uploadedAt = :uploadedAt, status = 'PENDING', reason = NULL WHERE id = :id")
    suspend fun markUploaded(id: String, uploadedAt: Long)

    @Query("UPDATE check_in_records SET status = 'COULDNT_SYNC', reason = :reason WHERE id = :id")
    suspend fun markCouldntSync(id: String, reason: String)

    @Query("UPDATE check_in_records SET status = 'PENDING', reason = NULL, attemptCount = 0, uploadedAt = NULL WHERE accountId = :accountId AND status = 'COULDNT_SYNC'")
    suspend fun resetFailedForRetry(accountId: String)

    // Update the status after server verification or sync failure.
    @Query("""
        UPDATE check_in_records
        SET status = :status,
            reason = :reason
        WHERE id = :id
    """)
    suspend fun updateStatus(
        id: String,
        status: CheckInStatus,
        reason: String?
    )

    // Number of check-ins waiting to sync.
    @Query("""
        SELECT COUNT(*) FROM check_in_records
        WHERE accountId = :accountId
        AND uploadedAt IS NULL
        AND status IN ('PENDING', 'SYNCING', 'COULDNT_SYNC')
    """)
    fun observeWaitingCount(accountId: String): Flow<Int>

    @Query("SELECT COUNT(*) FROM check_in_records WHERE accountId = :accountId AND uploadedAt IS NULL AND status = 'COULDNT_SYNC'")
    fun observeCouldntSyncCount(accountId: String): Flow<Int>

    // Retry after a wrong or expired code: only a rejected record is removed, never a pending or verified one
    @Query("DELETE FROM check_in_records WHERE id = :id AND status = 'REJECTED'")
    suspend fun deleteIfRejected(id: String)

    // Safe sign out: delete all successfully synced records
    @Query("DELETE FROM check_in_records WHERE uploadedAt IS NOT NULL")
    suspend fun clearSyncedRecords()
}
