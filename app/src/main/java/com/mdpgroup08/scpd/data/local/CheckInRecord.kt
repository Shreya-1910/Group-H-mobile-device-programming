package com.mdpgroup08.scpd.data.local

import androidx.room.Entity
import androidx.room.ColumnInfo
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "check_in_records",
    indices = [
        Index(
            value = ["accountId", "eventId"],
            unique = true
        )
    ]
)
data class CheckInRecord(

    @PrimaryKey
    val id: String,

    val accountId: String,

    val studentId: String,

    val eventId: String,

    @ColumnInfo(defaultValue = "'Event'") val eventTitle: String = "Event",

    val codeCounter: Long,

    val scannedAtLocal: Long,

    val method: CheckInMethod,

    // Complete signed payload needed to upload this record after process death.
    @ColumnInfo(defaultValue = "''") val clubId: String = "",
    @ColumnInfo(defaultValue = "'Student'") val studentName: String = "Student",
    @ColumnInfo(defaultValue = "''") val deviceId: String = "",
    val sixDigits: String? = null,
    val qrSignature: String? = null,
    @ColumnInfo(defaultValue = "0") val onlineAtScan: Boolean = false,
    @ColumnInfo(defaultValue = "0") val submittedAt: Long = 0,
    val keyId: String? = null,

    @ColumnInfo(defaultValue = "0") val sessionExpiredOver30Days: Boolean = false,

    val status: CheckInStatus,

    val reason: String? = null,

    val signature: String,

    val attemptCount: Int = 0,

    val uploadedAt: Long? = null,

    val lastAttemptAt: Long? = null,

    val syncDeadlineAt: Long,

    val createdAt: Long
)
