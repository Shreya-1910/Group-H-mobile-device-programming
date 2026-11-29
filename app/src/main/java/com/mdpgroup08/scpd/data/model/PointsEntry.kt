package com.mdpgroup08.scpd.data.model

import com.google.firebase.firestore.DocumentId

/** Append-only points ledger row written by trusted server code. Reversals are separate rows. */
data class PointsEntry(
    @DocumentId val id: String = "",
    val studentId: String = "",
    val eventId: String = "",
    val eventTitle: String = "",
    val category: String = "Other",
    val points: Int = 0,
    val status: String = "CREDITED",
    val reason: String = "",
    val createdAt: Long = 0L
)
