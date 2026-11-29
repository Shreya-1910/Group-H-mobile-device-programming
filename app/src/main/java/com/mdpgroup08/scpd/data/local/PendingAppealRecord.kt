package com.mdpgroup08.scpd.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Offline outbox for student appeals (R5-S6 EX1). */
@Entity(tableName = "pending_appeals")
data class PendingAppealRecord(
    @PrimaryKey val id: String,
    val studentId: String,
    val targetType: String,
    val targetId: String,
    val note: String,
    val createdAt: Long
)
