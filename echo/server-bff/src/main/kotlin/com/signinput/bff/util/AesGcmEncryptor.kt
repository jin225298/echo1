package com.signinput.bff.util

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * AES-256-GCM 字段加密工具
 *
 * 见架构 §4.1.1 第二层：字段级加密
 *   - 算法：AES-256-GCM（认证加密，防篡改）
 *   - IV：每次加密随机生成 12 字节，拼接在密文前
 *   - 输出：Base64(IV + 密文 + AuthTag)
 */
object AesGcmEncryptor {

    private const val ALGORITHM       = "AES/GCM/NoPadding"
    private const val GCM_IV_LENGTH   = 12    // 字节
    private const val GCM_TAG_LENGTH  = 128   // 位
    private const val AES_KEY_BITS    = 256

    private val secureRandom = SecureRandom()

    /**
     * 从 Base64 编码的密钥字符串构建 SecretKey
     *
     * 注意：密钥应从 KMS / 环境变量注入，禁止硬编码。
     */
    fun buildKey(base64Key: String): SecretKey {
        val keyBytes = Base64.getDecoder().decode(base64Key)
        require(keyBytes.size == AES_KEY_BITS / 8) {
            "AES 密钥必须为 256 位（32 字节），实际为 ${keyBytes.size * 8} 位"
        }
        return SecretKeySpec(keyBytes, "AES")
    }

    /**
     * 加密字段值
     *
     * @param plainText 明文字符串
     * @param key       AES-256 密钥
     * @return Base64(IV || CipherText || GCM_AuthTag)
     */
    fun encrypt(plainText: String, key: SecretKey): String {
        val iv = ByteArray(GCM_IV_LENGTH).also { secureRandom.nextBytes(it) }

        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH, iv))

        val cipherText = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))

        // 拼装：IV(12) + CipherText + AuthTag
        val combined = iv + cipherText
        return Base64.getEncoder().encodeToString(combined)
    }

    /**
     * 解密字段值
     *
     * @param base64CipherText Base64(IV || CipherText || GCM_AuthTag)
     * @param key              AES-256 密钥
     * @return 明文字符串
     */
    fun decrypt(base64CipherText: String, key: SecretKey): String {
        val combined  = Base64.getDecoder().decode(base64CipherText)

        require(combined.size > GCM_IV_LENGTH) { "密文长度不合法" }

        val iv         = combined.copyOfRange(0, GCM_IV_LENGTH)
        val cipherText = combined.copyOfRange(GCM_IV_LENGTH, combined.size)

        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH, iv))

        return String(cipher.doFinal(cipherText), Charsets.UTF_8)
    }

    /**
     * 生成新的 AES-256 密钥（Base64 编码，用于开发 / KMS 初始化）
     */
    fun generateKeyBase64(): String {
        val kg = KeyGenerator.getInstance("AES")
        kg.init(AES_KEY_BITS, secureRandom)
        return Base64.getEncoder().encodeToString(kg.generateKey().encoded)
    }
}
