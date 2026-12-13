package com.mdpgroup08.scpd.data.model

import com.google.firebase.firestore.DocumentId
import com.google.firebase.Timestamp

/** Append-only shared ledger row; every correction is a new, linked record. */
data class PointsEntry(
    @DocumentId val id: String = "",
    val studentId: String = "",
    val eventId: String = "",
    val eventTitle: String = "",
    val category: String = "Other",
    val points: Int = 0,
    val status: String = "CREDITED",
    val reason: String = "",
    val createdAt: Long = 0L,
    val serverCreatedAt: Timestamp? = null,
    val source: String = "ATTENDANCE",
    val reversesEntryId: String? = null,
    val relatedEntryId: String? = null,
    val actorId: String? = null,
    val appealId: String? = null
)
