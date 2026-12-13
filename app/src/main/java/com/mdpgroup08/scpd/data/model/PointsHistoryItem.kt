
package com.mdpgroup08.scpd.data.model

data class PointsHistoryItem(
    val id: String = "",
    val studentId: String = "",
    val eventId: String = "",
    val eventTitle: String = "",
    val points: Int = 0,
    val type: String = "",
    val reason: String = "",
    val timestamp: Long = 0L,
    val reversesEntryId: String? = null,
    val relatedEntryId: String? = null,
    val actorId: String? = null
)
