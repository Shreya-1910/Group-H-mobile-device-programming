package com.mdpgroup08.scpd.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PendingAppealDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(record: PendingAppealRecord)

    @Query("SELECT * FROM pending_appeals WHERE studentId = :studentId ORDER BY createdAt")
    suspend fun pendingFor(studentId: String): List<PendingAppealRecord>

    @Query("SELECT * FROM pending_appeals WHERE studentId = :studentId ORDER BY createdAt DESC")
    fun observePendingFor(studentId: String): Flow<List<PendingAppealRecord>>

    @Query("SELECT DISTINCT studentId FROM pending_appeals")
    suspend fun pendingAccountIds(): List<String>

    @Query("DELETE FROM pending_appeals WHERE id = :id")
    suspend fun delete(id: String)
}
