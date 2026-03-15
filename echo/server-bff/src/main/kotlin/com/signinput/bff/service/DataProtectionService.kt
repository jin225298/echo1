package com.signinput.bff.service

import com.signinput.bff.plugins.AuditLogs
import com.signinput.bff.plugins.OptimizeRecords
import com.signinput.bff.util.AesGcmEncryptor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.exposed.sql.SqlExpressionBuilder.lessEq
import org.jetbrains.exposed.sql.deleteWhere
import org.jetbrains.exposed.sql.transactions.experimental.newSuspendedTransaction
import org.slf4j.LoggerFactory
import javax.crypto.SecretKey
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import java.util.Base64

/**
 * 数据保护服务
 *
 * 实现架构 §4.1.1 描述的三层服务端数据保护：
 *
 * 第一层：伪匿名化（Pseudonymization）
 *   - 用 HMAC-SHA256(userId, server_secret) 替代明文 userId
 *   - 拖库后无法直接关联真实用户
 *
 * 第二层：字段级加密（Column-Level Encryption）
 *   - originalText / optimizedText 使用 AES-256-GCM 加密后 Base64 存储
 *   - 密钥通过环境变量注入（生产环境对接阿里云 KMS）
 *
 * 第三层：mode 字段消除（在调用方处理，不传入此服务）
 *
 * 附：IP 脱敏（用于 AuditLog）
 *   - 仅保留前两段：192.168.1.100 → 192.168.*.*
 *
 * 自动过期清理（v1.2 新增）
 *   - OptimizeRecord 保留 30 天（使用 expiresAt 字段过滤）
 *   - AuditLog 保留 90 天（基于 timestamp 字段计算截止时间）
 *   - 通过 startPeriodicCleanup 在应用启动时注册定时任务
 */
class DataProtectionService(
    hmacSecretBase64: String,
    aesKeyBase64: String
) {
    private val logger  = LoggerFactory.getLogger(DataProtectionService::class.java)
    private val hmacKey: SecretKeySpec
    private val aesKey: SecretKey

    init {
        val hmacBytes = Base64.getDecoder().decode(hmacSecretBase64)
        require(hmacBytes.size >= 32) { "HMAC secret 不得少于 32 字节" }
        hmacKey = SecretKeySpec(hmacBytes, "HmacSHA256")
        aesKey  = AesGcmEncryptor.buildKey(aesKeyBase64)
    }

    // ── 第一层：伪匿名化 ────────────────────────────────────────────

    /**
     * 计算 HMAC-SHA256(userId, server_secret)
     *
     * @return Base64 编码的 32 字节 HMAC，作为 pseudoUserId 存储
     */
    fun pseudonymize(userId: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(hmacKey)
        val digest = mac.doFinal(userId.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(digest)
    }

    // ── 第二层：字段级加密 ───────────────────────────────────────────

    /**
     * 加密文本字段（用于 originalText / optimizedText）
     *
     * @return AES-256-GCM 加密后的 Base64 字符串
     */
    fun encryptField(plainText: String): String =
        AesGcmEncryptor.encrypt(plainText, aesKey)

    /**
     * 解密文本字段
     *
     * @param cipherText AES-256-GCM 加密后的 Base64 字符串
     * @return 明文字符串
     */
    fun decryptField(cipherText: String): String =
        AesGcmEncryptor.decrypt(cipherText, aesKey)

    // ── IP 脱敏（AuditLog 使用）──────────────────────────────────────

    /**
     * 对 IPv4 地址脱敏，仅保留前两段
     *
     * 示例：192.168.1.100 → "192.168.*.*"
     *
     * 对于 IPv6 或解析失败的地址，统一返回 "*.*.*.*"
     */
    fun maskIp(ip: String): String {
        if (ip.isBlank()) return "*.*.*.*"
        val parts = ip.trim().split(".")
        if (parts.size == 4) {
            return "${parts[0]}.${parts[1]}.*.*"
        }
        // IPv6 或其他格式：只保留第一段
        val colonParts = ip.split(":")
        return if (colonParts.size > 1) "${colonParts[0]}:*" else "*.*.*.*"
    }

    // ── 过期时间计算 ─────────────────────────────────────────────────

    /**
     * 计算 OptimizeRecord 的过期时间戳（30 天后）
     */
    fun optimizeRecordExpiresAt(retentionDays: Int = 30): Long =
        System.currentTimeMillis() + retentionDays.toLong() * 24 * 60 * 60 * 1000

    /**
     * 计算 AuditLog 的过期时间戳（90 天后）
     */
    fun auditLogExpiresAt(retentionDays: Int = 90): Long =
        System.currentTimeMillis() + retentionDays.toLong() * 24 * 60 * 60 * 1000

    // ── 自动过期清理（v1.2 新增）────────────────────────────────────

    /**
     * 清理已过期的 OptimizeRecord
     *
     * 删除 expiresAt <= 当前时间的记录（架构 §4.1.1：保留 30 天）
     *
     * @return 实际删除的行数
     */
    suspend fun cleanExpiredOptimizeRecords(): Int {
        return try {
            val now = System.currentTimeMillis()
            val count = newSuspendedTransaction {
                OptimizeRecords.deleteWhere { OptimizeRecords.expiresAt lessEq now }
            }
            logger.info("Cleaned {} expired optimize records (cutoff={})", count, now)
            count
        } catch (e: Exception) {
            logger.error("Failed to clean expired optimize records: {}", e.message)
            0
        }
    }

    /**
     * 清理已过期的 AuditLog
     *
     * 删除 timestamp <= (当前时间 - retentionDays) 的记录（架构 §4.1.1：保留 90 天）
     *
     * @param retentionDays 保留天数，默认 90 天
     * @return 实际删除的行数
     */
    suspend fun cleanExpiredAuditLogs(retentionDays: Int = 90): Int {
        return try {
            val cutoff = System.currentTimeMillis() - retentionDays.toLong() * 24 * 60 * 60 * 1000
            val count = newSuspendedTransaction {
                AuditLogs.deleteWhere { AuditLogs.timestamp lessEq cutoff }
            }
            logger.info("Cleaned {} expired audit logs (cutoff={})", count, cutoff)
            count
        } catch (e: Exception) {
            logger.error("Failed to clean expired audit logs: {}", e.message)
            0
        }
    }

    /**
     * 在给定协程作用域内启动周期性清理任务
     *
     * - 应在应用启动后调用一次（见 Application.kt module() 函数）
     * - 默认每 24 小时执行一次完整清理
     * - 错误不会导致调度停止，下一个周期继续执行
     *
     * @param scope         绑定应用生命周期的协程作用域
     * @param intervalHours 清理间隔（小时），默认 24
     */
    fun startPeriodicCleanup(scope: CoroutineScope, intervalHours: Long = 24) {
        scope.launch {
            logger.info("DataProtection periodic cleanup scheduled: every {} hours", intervalHours)
            // 首次延迟 1 小时（避免与应用启动时的其他初始化竞争）
            delay(60 * 60 * 1000L)
            while (true) {
                try {
                    val deletedRecords = cleanExpiredOptimizeRecords()
                    val deletedLogs    = cleanExpiredAuditLogs()
                    logger.info(
                        "Periodic cleanup completed: optimize_records={}, audit_logs={}",
                        deletedRecords, deletedLogs
                    )
                } catch (e: Exception) {
                    logger.error("Periodic cleanup error (will retry next cycle): {}", e.message)
                }
                delay(intervalHours * 3600 * 1000L)
            }
        }
    }
}
