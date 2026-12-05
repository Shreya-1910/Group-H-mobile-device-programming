package com.mdpgroup08.scpd.data.attendance

import com.mdpgroup08.scpd.data.attendance.CheckInSigner.Check
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

class CheckInSignerTest {

    /** A software key standing in for the phone's Keystore key (same algorithm). */
    private fun newKey(): KeyPair = KeyPairGenerator.getInstance("EC").apply {
        initialize(ECGenParameterSpec("secp256r1"))
    }.generateKeyPair()

    private fun publicB64(k: KeyPair) = Base64.getEncoder().encodeToString(k.public.encoded)

    private fun sign(k: KeyPair, payload: String): String {
        val s = Signature.getInstance(CheckInSigner.ALGORITHM)
        s.initSign(k.private)
        s.update(payload.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(s.sign())
    }

    private fun payload(sixDigits: String = "123456", submittedAt: Long = 1_000L) = CheckInSigner.payload(
        "ev1", "stu1", "dev1", "CODE", sixDigits, null, null, online = true, submittedAt = submittedAt
    )

    private val key = newKey()
    private val pub = publicB64(key)
    private val keyId = CheckInSigner.keyIdOf(pub)

    private fun check(p: String, sig: String?, id: String? = keyId, device: String = "dev1",
                      regKey: String? = pub, regKeyId: String? = keyId, regDevice: String? = "dev1") =
        CheckInSigner.check(p, sig, id, device, regKey, regKeyId, regDevice)

    @Test
    fun signedByRegisteredPhoneIsValid() {
        val p = payload()
        assertEquals(Check.VALID, check(p, sign(key, p)))
    }

    @Test
    fun editedCodeIsTampered() {
        val sig = sign(key, payload("123456"))
        assertEquals(Check.TAMPERED, check(payload("654321"), sig))
    }

    @Test
    fun editedTimeIsTampered() {
        val sig = sign(key, payload(submittedAt = 1_000L))
        assertEquals(Check.TAMPERED, check(payload(submittedAt = 2_000L), sig))
    }

    @Test
    fun otherPhoneIsWrongPhone() {
        val p = payload()
        assertEquals(Check.WRONG_PHONE, check(p, sign(key, p), device = "dev2"))
    }

    @Test
    fun newKeyAfterResetGoesToReviewNotRejected() {
        val other = newKey()
        val p = payload()
        val otherId = CheckInSigner.keyIdOf(publicB64(other))
        assertEquals(Check.KEY_UNAVAILABLE, check(p, sign(other, p), id = otherId))
    }

    @Test
    fun unsignedOrNoRegisteredKeyGoesToReview() {
        val p = payload()
        assertEquals(Check.KEY_UNAVAILABLE, check(p, null))
        assertEquals(Check.KEY_UNAVAILABLE, check(p, sign(key, p), regKey = null, regKeyId = null))
    }

    @Test
    fun signatureFromAnotherKeyWithSameIdIsTampered() {
        // someone signs with their own key but copies the registered key id
        val attacker = newKey()
        val p = payload()
        assertEquals(Check.TAMPERED, check(p, sign(attacker, p)))
    }

    @Test
    fun garbageSignatureDoesNotCrash() {
        assertFalse(CheckInSigner.verify(pub, payload(), "not-base64!!"))
        assertEquals(Check.TAMPERED, check(payload(), "AAAA"))
    }

    @Test
    fun keyIdIsStable() {
        assertEquals(CheckInSigner.keyIdOf(pub), CheckInSigner.keyIdOf(pub))
        assertTrue(CheckInSigner.keyIdOf(pub).length == 16)
    }
}
