package com.mdpgroup08.scpd.data.attendance

import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * Device-key signatures for check-ins (R4-S17 AC2/AC4, R3-S10 AC2).
 *
 * The student's phone signs each check-in with a private key that never leaves its
 * Android Keystore. The club's phone checks the signature with the public key the student's
 * phone registered once. If anything in the record is changed after it was made, the
 * signature no longer matches. Pure Kotlin (java.security), so it is unit tested.
 */
object CheckInSigner {

    const val ALGORITHM = "SHA256withECDSA"

    /** What the club side found when it checked the signature. */
    enum class Check {
        /** Signed by this student's registered phone, and nothing was changed. */
        VALID,
        /** The record was changed after it was signed (R4-S17 AC2). */
        TAMPERED,
        /** Made on a phone that isn't the student's registered phone (R4-S17 EX2). */
        WRONG_PHONE,
        /** No usable key: not signed, no key registered, or the phone's key changed (R4-S17 EX3). */
        KEY_UNAVAILABLE
    }

    /**
     * The exact text that is signed. Every field that decides the result is included, in a
     * fixed order, so changing any of them breaks the signature.
     */
    fun payload(
        eventId: String,
        studentId: String,
        deviceId: String,
        method: String,
        sixDigits: String?,
        qrCounter: Long?,
        qrSignature: String?,
        online: Boolean,
        submittedAt: Long
    ): String = listOf(
        "SCPD-CHECKIN-1", eventId, studentId, deviceId, method,
        sixDigits ?: "", qrCounter?.toString() ?: "", qrSignature ?: "",
        online.toString(), submittedAt.toString()
    ).joinToString("|")

    /** Short id of a public key, so the club can tell "different key" from "edited record". */
    fun keyIdOf(publicKeyBase64: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(Base64.getDecoder().decode(publicKeyBase64))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    fun verify(publicKeyBase64: String, payload: String, signatureBase64: String): Boolean = try {
        val sig = Signature.getInstance(ALGORITHM)
        sig.initVerify(publicKey(publicKeyBase64))
        sig.update(payload.toByteArray(Charsets.UTF_8))
        sig.verify(Base64.getDecoder().decode(signatureBase64))
    } catch (e: Exception) {
        false
    }

    /**
     * Decides the [Check] for one record.
     * @param registeredKey the student's registered public key, or null if none was registered
     * @param registeredKeyId its key id
     * @param registeredDeviceId the phone the key was registered from
     */
    fun check(
        payload: String,
        signature: String?,
        keyId: String?,
        recordDeviceId: String,
        registeredKey: String?,
        registeredKeyId: String?,
        registeredDeviceId: String?
    ): Check {
        // EX2: a different phone from the registered one
        if (registeredDeviceId != null && registeredDeviceId.isNotBlank() && recordDeviceId != registeredDeviceId) {
            return Check.WRONG_PHONE
        }
        // EX3: no signature, no registered key, or the phone made a new key (reset / lock changed)
        if (signature.isNullOrBlank() || registeredKey == null || keyId != registeredKeyId) {
            return Check.KEY_UNAVAILABLE
        }
        // AC2: same key, but the record no longer matches what was signed
        return if (verify(registeredKey, payload, signature)) Check.VALID else Check.TAMPERED
    }

    private fun publicKey(base64: String): PublicKey =
        KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(base64)))
}
