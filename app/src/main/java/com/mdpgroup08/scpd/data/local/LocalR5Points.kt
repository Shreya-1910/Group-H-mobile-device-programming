package com.mdpgroup08.scpd.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.mdpgroup08.scpd.data.model.PointsEntry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** A local copy of an authoritative Firestore ledger row. Room never awards points. */
@Entity(
    tableName = "local_points_entries",
    indices = [Index(value = ["studentId"]), Index(value = ["eventId"])]
)
data class LocalPointsRecord(
    @PrimaryKey val id: String,
    val studentId: String,
    val eventId: String,
    val eventTitle: String,
    val category: String,
    val points: Int,
    val status: String,
    val reason: String,
    val createdAt: Long
)

@Dao
interface LocalR5PointsDao {
    @Query("SELECT * FROM local_points_entries WHERE studentId = :studentId ORDER BY createdAt DESC")
    fun observeStudentEntries(studentId: String): Flow<List<LocalPointsRecord>>

    @Query("SELECT * FROM local_points_entries WHERE studentId = :studentId ORDER BY createdAt DESC LIMIT :limit OFFSET :offset")
    suspend fun getStudentPage(studentId: String, limit: Int, offset: Int): List<LocalPointsRecord>

    @Query("SELECT COUNT(*) FROM local_points_entries WHERE studentId = :studentId")
    suspend fun countStudentEntries(studentId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun cache(records: List<LocalPointsRecord>)

    @Query("DELETE FROM local_points_entries WHERE studentId = :studentId")
    suspend fun clearStudent(studentId: String)

    @Query("DELETE FROM local_points_entries")
    suspend fun clearAll()
}

/** Device-local cache only; mutations must go through FirebasePointsRepository. */
class LocalR5PointsRepository(private val dao: LocalR5PointsDao) {
    fun observeCached(studentId: String): Flow<List<PointsEntry>> =
        dao.observeStudentEntries(studentId).map { rows -> rows.map { it.toPointsEntry() } }

    suspend fun cache(entries: List<PointsEntry>) {
        if (entries.isEmpty()) return
        dao.cache(entries.map { row ->
            LocalPointsRecord(
                id = row.id,
                studentId = row.studentId,
                eventId = row.eventId,
                eventTitle = row.eventTitle,
                category = row.category,
                points = row.points,
                status = row.status,
                reason = row.reason,
                createdAt = row.createdAt
            )
        })
    }

    suspend fun loadCachedPage(studentId: String, offset: Int, limit: Int = 20): List<PointsEntry> =
        dao.getStudentPage(studentId, limit, offset).map { it.toPointsEntry() }

    suspend fun hasCachedAfter(studentId: String, offset: Int): Boolean =
        dao.countStudentEntries(studentId) > offset

    suspend fun clearStudent(studentId: String) = dao.clearStudent(studentId)

    private fun LocalPointsRecord.toPointsEntry() = PointsEntry(
        id = id,
        studentId = studentId,
        eventId = eventId,
        eventTitle = eventTitle,
        category = category,
        points = points,
        status = status,
        reason = reason,
        createdAt = createdAt
    )
}
