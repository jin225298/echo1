package com.signinput.bff.service

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class DataProtectionServiceTest {

    // 测试密钥（仅用于测试，不得用于生产）
    private val hmacSecretBase64 = java.util.Base64.getEncoder()
        .encodeToString(ByteArray(32) { it.toByte() })
    private val aesKeyBase64 = java.util.Base64.getEncoder()
        .encodeToString(ByteArray(32) { (it + 10).toByte() })

    private val sut = DataProtectionService(hmacSecretBase64, aesKeyBase64)

    @Test
    fun `pseudonymize same userId returns same result`() {
        val userId = "user-123"
        val result1 = sut.pseudonymize(userId)
        val result2 = sut.pseudonymize(userId)
        assertEquals(result1, result2)
    }

    @Test
    fun `pseudonymize different userIds return different results`() {
        val result1 = sut.pseudonymize("user-001")
        val result2 = sut.pseudonymize("user-002")
        assertNotEquals(result1, result2)
    }

    @Test
    fun `pseudonymize does not contain original userId`() {
        val userId = "user-abc-123"
        val result = sut.pseudonymize(userId)
        assert(!result.contains(userId)) { "伪匿名化结果不应包含原始 userId" }
    }

    @Test
    fun `encryptField then decryptField returns original text`() {
        val original = "我明天想去医院检查"
        val encrypted = sut.encryptField(original)
        val decrypted = sut.decryptField(encrypted)
        assertEquals(original, decrypted)
    }

    @Test
    fun `encryptField produces different ciphertext each time (random IV)`() {
        val original = "饭 吃 我 想"
        val encrypted1 = sut.encryptField(original)
        val encrypted2 = sut.encryptField(original)
        // 每次加密使用随机 IV，密文应不同
        assertNotEquals(encrypted1, encrypted2)
    }

    @Test
    fun `maskIp hides last two octets for IPv4`() {
        assertEquals("192.168.*.*", sut.maskIp("192.168.1.100"))
        assertEquals("10.0.*.*",    sut.maskIp("10.0.0.1"))
    }

    @Test
    fun `maskIp handles empty input`() {
        assertEquals("*.*.*.*", sut.maskIp(""))
    }

    @Test
    fun `optimizeRecordExpiresAt is 30 days from now`() {
        val now     = System.currentTimeMillis()
        val expires = sut.optimizeRecordExpiresAt(30)
        val diff    = expires - now
        val diffDays = diff / (24 * 60 * 60 * 1000)
        assertEquals(30L, diffDays)
    }
}
