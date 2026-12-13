package com.mdpgroup08.scpd.data.model

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.IgnoreExtraProperties

/**
 * User data model storing role, study details, device key, and account status (R6).
 */
@IgnoreExtraProperties
data class User(
    val id: String = "",
    val name: String = "",
    val email: String = "",
    val role: String = "STUDENT",                 // R6-S2: "STUDENT", "CLUB", "ADMIN"
    val clubId: String? = null,
    val clubName: String? = null,
    val pdpaAccepted: Boolean = false,            // R6-S1: Privacy notice acceptance
    val accountStatus: String = AccountStatus.ACTIVE.name, // R6-S1, R6-S4, R6-S5
    val registeredAt: Long = System.currentTimeMillis(),
    val createdAt: Long? = null,
    val pointsTarget: Int? = null,

    // R6-S3: One phone per account (Keystore public key & device ID)
    val publicKey: String? = null,
    val deviceId: String? = null,

    // R6-S4: Study details
    val currentYear: Int? = null,
    val degreeName: String? = null,
    val degreeLength: Int? = null,
    val startYear: Int? = null,
    val expectedEndYear: Int? = null,              // Calculated: startYear + degreeLength
    val extensionEndDate: Long? = null,           // Admin extension end date (R6-S4 EX2)
    val pointsTarget: Int? = null,                // R5-S10: nullable programme-configured target

    // R6-S5: Deactivation & email bounce tracking
    val emailBounceCount: Int = 0,
    val deactivatedAt: Long? = null
)

fun DocumentSnapshot.toUserObject(): User? {
    if (!exists()) return null
    val user = try { toObject(User::class.java) } catch (_: Exception) { null } ?: return null
    return if (user.id.isBlank()) user.copy(id = id) else user
}
