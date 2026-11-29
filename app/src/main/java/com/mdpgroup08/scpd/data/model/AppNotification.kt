package com.mdpgroup08.scpd.data.model

import com.google.firebase.firestore.DocumentId

data class AppNotification(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val message: String = "",
    val createdAt: Long = 0L,
    val read: Boolean = false,
    val target: String = "student_points"
)
