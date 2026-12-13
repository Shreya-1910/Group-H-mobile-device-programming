package com.mdpgroup08.scpd.data.model

/**
 * Immutable audit entry written whenever an admin action
 * or security event occurs (R6-S6).
 */
data class AuditEntry(
    val id: String = "",
    val actorId: String = "",
    val action: String = "",
    val targetId: String = "",
    val reason: String = "",
    val verified2Fa: Boolean = true,
    val timestamp: Long = System.currentTimeMillis()
)