package com.mdpgroup08.scpd.data.repository

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import com.mdpgroup08.scpd.data.attendance.CheckInSigner
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

/**
 * The student phone's check-in signing key (R4-S17 AC4, R3-S10 AC2).
 * The private key is created inside the Android Keystore and can never be read out of it,
 * so only this phone can make a valid signature. Separate from the login key (R6-S3).
 */
class CheckInKeyStore {

    /** Public key (Base64 X.509) to register, or null if this phone can't make a key. */
    fun publicKey(): String? = try {
        val ks = keyStore()
        if (!ks.containsAlias(ALIAS)) create()
        Base64.getEncoder().encodeToString(keyStore().getCertificate(ALIAS).publicKey.encoded)
    } catch (e: Exception) {
        Log.w("SCPD-CheckIn", "No check-in key on this phone", e)
        null
    }

    fun keyId(): String? = publicKey()?.let(CheckInSigner::keyIdOf)

    /** Signs [payload], or returns null if the key can't be used (R4-S17 EX3). */
    fun sign(payload: String): String? = try {
        if (publicKey() == null) null
        else {
            val key = keyStore().getKey(ALIAS, null) as PrivateKey
            val s = Signature.getInstance(CheckInSigner.ALGORITHM)
            s.initSign(key)
            s.update(payload.toByteArray(Charsets.UTF_8))
            Base64.getEncoder().encodeToString(s.sign())
        }
    } catch (e: Exception) {
        Log.w("SCPD-CheckIn", "Couldn't sign the check-in", e)
        null
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun create() {
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, ANDROID_KEYSTORE).apply {
            initialize(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .build()
            )
        }.generateKeyPair()
    }

    companion object {
        private const val ALIAS = "scpd_checkin_signing_v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    }
}
