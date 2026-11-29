package com.mdpgroup08.scpd.data.local

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CheckInDaoTest {

    private lateinit var database: AppDatabase
    private lateinit var dao: CheckInDao

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        database = Room.inMemoryDatabaseBuilder(
            context,
            AppDatabase::class.java
        )
            .allowMainThreadQueries()
            .build()

        dao = database.checkInDao()
    }

    @After
    fun teardown() {
        database.close()
    }

    private fun createRecord(
        id: String = "record-1",
        accountId: String = "account-A",
        eventId: String = "event-1",
        status: CheckInStatus = CheckInStatus.PENDING,
        attemptCount: Int = 0
    ) = CheckInRecord(
        id = id,
        accountId = accountId,
        studentId = accountId,
        eventId = eventId,
        codeCounter = 1L,
        scannedAtLocal = 1000L,
        method = CheckInMethod.QR,
        status = status,
        signature = "test-signature",
        attemptCount = attemptCount,
        syncDeadlineAt = 999999999L,
        createdAt = 1000L
    )

    @Test
    fun insertAndRetrieveOfflineCheckIn() = runBlocking {
        val record = createRecord()

        dao.insert(record)

        val saved = dao.getById(record.id)

        assertNotNull(saved)
        assertEquals(record.id, saved?.id)
        assertEquals(record.eventId, saved?.eventId)
        assertEquals(record.accountId, saved?.accountId)
        assertEquals(CheckInStatus.PENDING, saved?.status)
    }

    @Test
    fun duplicateAccountAndEventIsRejected() = runBlocking {
        dao.insert(createRecord(id = "record-1"))

        try {
            dao.insert(createRecord(id = "record-2"))
            fail("A duplicate check-in for the same account and event should be rejected.")
        } catch (_: SQLiteConstraintException) {
            // Expected: unique accountId + eventId index.
        }
    }

    @Test
    fun differentAccountsCanHaveCheckInsForSameEvent() = runBlocking {
        dao.insert(
            createRecord(
                id = "record-A",
                accountId = "account-A"
            )
        )

        dao.insert(
            createRecord(
                id = "record-B",
                accountId = "account-B"
            )
        )

        assertNotNull(dao.getById("record-A"))
        assertNotNull(dao.getById("record-B"))

        assertEquals(1, dao.getPending("account-A").size)
        assertEquals(1, dao.getPending("account-B").size)
    }

    @Test
    fun pendingRecordsAreScopedToTheirAccount() = runBlocking {
        dao.insert(createRecord(id = "record-A", accountId = "account-A", eventId = "event-1"))
        dao.insert(createRecord(id = "record-B", accountId = "account-B"))

        val accountARecords = dao.observeAll("account-A").first()

        assertEquals(1, accountARecords.size)
        assertEquals("record-A", accountARecords.first().id)
    }

    @Test
    fun pendingCountIncludesUnsyncedRecordsOnly() = runBlocking {
        dao.insert(createRecord(id = "record-A", accountId = "account-A", eventId = "event-1"))
        dao.insert(createRecord(id = "record-B", accountId = "account-A", eventId = "event-2"))

        assertEquals(2, dao.observeWaitingCount("account-A").first())
        assertEquals(0, dao.observeWaitingCount("account-B").first())
    }

    @Test
    fun syncAttemptUpdatesAttemptCountAndTimestamp() = runBlocking {
        dao.insert(createRecord())

        dao.recordAttempt("record-1", 2000L)
        dao.markSyncing("record-1")

        val updated = dao.getById("record-1")

        assertEquals(1, updated?.attemptCount)
        assertEquals(2000L, updated?.lastAttemptAt)
        assertEquals(CheckInStatus.SYNCING, updated?.status)
    }

    @Test
    fun successfulUploadRecordsUploadTime() = runBlocking {
        dao.insert(createRecord())

        dao.markSyncing("record-1")
        dao.markUploaded("record-1", 3000L)

        val updated = dao.getById("record-1")

        assertEquals(CheckInStatus.PENDING, updated?.status)
        assertEquals(3000L, updated?.uploadedAt)
        assertNull(updated?.reason)

        assertTrue(dao.getNotUploaded("account-A").isEmpty())
        assertEquals(0, dao.observeWaitingCount("account-A").first())
    }

    @Test
    fun failedUploadCanBeMarkedForRetry() = runBlocking {
        dao.insert(createRecord())

        dao.recordAttempt("record-1", 2000L)
        dao.markCouldntSync("record-1", "Upload failed")

        val failed = dao.getById("record-1")

        assertEquals(CheckInStatus.COULDNT_SYNC, failed?.status)
        assertEquals("Upload failed", failed?.reason)
        assertEquals(1, dao.observeCouldntSyncCount("account-A").first())
    }

    @Test
    fun failedRecordsCanBeResetForRetry() = runBlocking {
        dao.insert(
            createRecord(
                attemptCount = 5
            )
        )

        dao.markCouldntSync("record-1", "Upload failed")
        dao.resetFailedForRetry("account-A")

        val updated = dao.getById("record-1")

        assertEquals(CheckInStatus.PENDING, updated?.status)
        assertNull(updated?.reason)
        assertEquals(0, updated?.attemptCount)
        assertNull(updated?.uploadedAt)
        assertEquals(0, dao.observeCouldntSyncCount("account-A").first())
        assertEquals(1, dao.observeWaitingCount("account-A").first())
    }

    @Test
    fun statusCanBeUpdatedWithReason() = runBlocking {
        dao.insert(createRecord())

        dao.updateStatus(
            id = "record-1",
            status = CheckInStatus.REJECTED,
            reason = "Invalid check-in"
        )

        val updated = dao.getById("record-1")

        assertEquals(CheckInStatus.REJECTED, updated?.status)
        assertEquals("Invalid check-in", updated?.reason)
    }

    @Test
    fun otherAccountWaitingCountIsCorrect() = runBlocking {
        dao.insert(createRecord(id = "record-A", accountId = "account-A", eventId = "event-1"))
        dao.insert(createRecord(id = "record-B", accountId = "account-B"))

        assertEquals(
            1,
            dao.observeOtherAccountWaitingCount("account-A").first()
        )
    }
}


