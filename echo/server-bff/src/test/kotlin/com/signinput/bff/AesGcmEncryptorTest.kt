package com.signinput.bff.util

import org.junit.Test
import javax.crypto.AEADBadTagException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AesGcmEncryptorTest {

    private val key = AesGcmEncryptor.buildKey(
        AesGcmEncryptor.generateKeyBase64()
    )

    @Test
    fun `encrypt and decrypt round-trip returns original`() {
        val original  = "测试加密文本 Sign-Input BFF"
        val encrypted = AesGcmEncryptor.encrypt(original, key)
        val decrypted = AesGcmEncryptor.decrypt(encrypted, key)
        assertEquals(original, decrypted)
    }

    @Test
    fun `encrypt produces different output each time due to random IV`() {
        val text = "same text"
        val enc1 = AesGcmEncryptor.encrypt(text, key)
        val enc2 = AesGcmEncryptor.encrypt(text, key)
        assert(enc1 != enc2) { "每次加密应使用不同随机 IV，密文应不同" }
    }

    @Test
    fun `decrypt with wrong key throws exception`() {
        val original  = "hello"
        val encrypted = AesGcmEncryptor.encrypt(original, key)

        val wrongKey = AesGcmEncryptor.buildKey(AesGcmEncryptor.generateKeyBase64())
        assertFailsWith<Exception> {
            AesGcmEncryptor.decrypt(encrypted, wrongKey)
        }
    }

    @Test
    fun `generateKeyBase64 produces 256-bit key`() {
        val base64 = AesGcmEncryptor.generateKeyBase64()
        val bytes  = java.util.Base64.getDecoder().decode(base64)
        assertEquals(32, bytes.size, "AES-256 密钥应为 32 字节")
    }
}
