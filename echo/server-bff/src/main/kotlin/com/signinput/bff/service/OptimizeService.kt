package com.signinput.bff.service

import com.signinput.bff.OptimizeServiceException
import com.signinput.bff.OptimizeTimeoutException
import com.signinput.bff.client.QwenClient
import com.signinput.bff.model.AbVariant
import com.signinput.bff.model.MultiOptimizeResponse
import com.signinput.bff.model.OptimizeContext
import com.signinput.bff.model.OptimizeMode
import com.signinput.bff.model.OptimizeRecord
import com.signinput.bff.model.OptimizeResponse
import com.signinput.bff.model.OutputVariantDto
import com.signinput.bff.plugins.OptimizeRecords
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.transactions.experimental.newSuspendedTransaction
import org.slf4j.LoggerFactory
import redis.clients.jedis.JedisPool
import java.util.UUID
import kotlin.math.abs

/**
 * 语序优化服务
 *
 * 缓存策略（见架构 §4.2）：
 *   L3：Redis 跨用户缓存（容量 10000，TTL 2 小时）
 *   L4：通义千问 API 兜底
 *
 * 注：L1（客户端内存 LRU）和 L2（SQLite 持久缓存）由 Android 客户端负责，
 *     服务端不实现。
 *
 * 数据保护（见架构 §4.1.1）：
 *   - 入库前对 userId 伪匿名化
 *   - originalText / optimizedText 字段级加密
 *   - mode 字段不入库，聚合统计单独记录
 *
 * A/B 测试框架（见架构 §2.1 / §11.3）：
 *   - 基于 pseudoUserId 哈希值一致性分配变体 A/B
 *   - 各变体使用不同 Prompt 策略，由 QwenClient 区分
 *   - 变体分配结果记录在每日统计中（不关联用户）
 *
 * 缓存命中统计：
 *   - L3 命中 / 未命中计数存储在 Redis hash（cache:stats:{date}）
 *   - 通过 getCacheStats() 暴露，用于监控仪表盘
 */
class OptimizeService(
    private val qwenClient: QwenClient,
    private val dataProtection: DataProtectionService,
    private val jedisPool: JedisPool,
    private val redisCacheTtlSeconds: Long = 7200L
) {
    private val logger = LoggerFactory.getLogger(OptimizeService::class.java)

    /**
     * 执行语序优化
     *
     * 流程：
     *   1. 参数校验
     *   2. 伪匿名化 userId → 分配 A/B 变体
     *   3. 查 L3 Redis 缓存（命中 → 直接返回）
     *   4. 未命中 → 调用通义千问 L4
     *   5. 写 L3 缓存 + 入库（加密存储） + 聚合统计
     *
     * @param userId  真实用户 ID（仅用于数据保护，不明文存储）
     * @param text    用户输入的手语/普通文本
     * @param mode    优化模式
     * @param context 优化上下文（v1.3 更新：支持 OptimizeContext 对象）
     */
    suspend fun optimize(
        userId: String,
        text: String,
        mode: OptimizeMode,
        context: OptimizeContext?
    ): OptimizeResponse {
        require(text.isNotBlank()) { "输入文本不能为空" }
        require(text.length <= 500) { "输入文本不能超过 500 字符" }

        val startMs = System.currentTimeMillis()

        // 伪匿名化（用于变体分配和入库，不存储明文 userId）
        val pseudoUserId = dataProtection.pseudonymize(userId)

        // ── A/B 变体分配 ─────────────────────────────────────────────
        val variant = assignAbVariant(pseudoUserId)
        logger.debug("A/B variant assigned: userId={}, variant={}", userId.take(4) + "***", variant)

        // ── L3：Redis 缓存查询 ────────────────────────────────────────
        val cacheKey = buildCacheKey(text, mode)
        val cached   = getFromRedis(cacheKey)

        if (cached != null) {
            logger.debug("L3 cache hit: key={}", cacheKey)
            trackCacheHit(isHit = true)
            val elapsedMs = System.currentTimeMillis() - startMs
            return OptimizeResponse(
                optimized        = cached,
                confidence       = 1.0,
                processingTimeMs = elapsedMs
            )
        }

        trackCacheHit(isHit = false)

        // ── 构建上下文字符串（v1.3 更新）─────────────────────────────
        // 将 OptimizeContext 转换为字符串传递给 QwenClient
        val contextStr = buildContextString(context)

        // ── L4：通义千问 API ──────────────────────────────────────────
        val qwenResult = try {
            qwenClient.optimize(text = text, mode = mode, context = contextStr, variant = variant)
        } catch (e: OptimizeTimeoutException) {
            throw e
        } catch (e: Exception) {
            logger.error("QwenClient error: {}", e.message)
            throw OptimizeServiceException("调用优化服务失败：${e.message}")
        }

        val processingTimeMs = System.currentTimeMillis() - startMs

        // ── 写入 Redis 缓存 ────────────────────────────────────────────
        putToRedis(cacheKey, qwenResult.optimizedText, redisCacheTtlSeconds)

        // ── 入库（字段级加密 + 伪匿名化）──────────────────────────────
        saveOptimizeRecord(
            pseudoUserId     = pseudoUserId,
            originalText     = text,
            optimizedText    = qwenResult.optimizedText,
            processingTimeMs = processingTimeMs
        )

        // ── 聚合统计（mode + variant，不关联用户）────────────────────
        incrementDailyStats(mode, variant)

        return OptimizeResponse(
            optimized        = qwenResult.optimizedText,
            confidence       = qwenResult.confidence,
            processingTimeMs = processingTimeMs
        )
    }

    /**
     * 生成多种输出变体（长按预览栏选择用）
     */
    suspend fun optimizeMulti(
        userId: String,
        text: String,
        mode: OptimizeMode,
        context: OptimizeContext?
    ): MultiOptimizeResponse {
        require(text.isNotBlank()) { "输入文本不能为空" }
        require(text.length <= 500) { "输入文本不能超过 500 字符" }

        val startMs = System.currentTimeMillis()
        val pseudoUserId = dataProtection.pseudonymize(userId)
        val variant = assignAbVariant(pseudoUserId)
        val contextStr = buildContextString(context)

        val result = try {
            qwenClient.optimizeMulti(text = text, mode = mode, context = contextStr, variant = variant)
        } catch (e: OptimizeTimeoutException) {
            throw e
        } catch (e: Exception) {
            logger.error("QwenClient multi-output error: {}", e.message)
            throw OptimizeServiceException("调用优化服务失败：${e.message}")
        }

        val processingTimeMs = System.currentTimeMillis() - startMs

        return MultiOptimizeResponse(
            variants = result.variants.map { v ->
                OutputVariantDto(label = v.label, text = v.text, style = v.style)
            },
            processingTimeMs = processingTimeMs
        )
    }

    private fun buildContextString(context: OptimizeContext?): String? {
        if (context == null) return null
        
        val parts = mutableListOf<String>()
        context.appPackage?.let { parts.add("appPackage=$it") }
        
        return if (parts.isNotEmpty()) parts.joinToString(", ") else null
    }

    /**
     * 查询当日 L3 缓存命中统计
     *
     * 返回 map：{ "hits": <命中数>, "misses": <未命中数>, "hit_rate": <命中率百分比> }
     * 若 Redis 不可用，返回空 map。
     */
    fun getCacheStats(): Map<String, Long> {
        return try {
            val statsKey = "cache:stats:${java.time.LocalDate.now()}"
            val raw = jedisPool.resource.use { jedis -> jedis.hgetAll(statsKey) }
                ?.mapValues { it.value.toLongOrNull() ?: 0L }
                ?: return emptyMap()

            val hits   = raw["hits"]   ?: 0L
            val misses = raw["misses"] ?: 0L
            val total  = hits + misses
            val rate   = if (total > 0) hits * 100L / total else 0L

            mapOf("hits" to hits, "misses" to misses, "hit_rate_pct" to rate)
        } catch (e: Exception) {
            logger.warn("Failed to get cache stats: {}", e.message)
            emptyMap()
        }
    }

    // ── 私有方法 ────────────────────────────────────────────────────

    /**
     * A/B 变体分配算法
     *
     * 基于 pseudoUserId 哈希值一致性分配，相同用户始终分配同一变体，
     * 且两组比例接近 50:50。
     */
    private fun assignAbVariant(pseudoUserId: String): AbVariant =
        if (abs(pseudoUserId.hashCode()) % 2 == 0) AbVariant.A else AbVariant.B

    private fun buildCacheKey(text: String, mode: OptimizeMode): String =
        "opt:${mode.name.lowercase()}:${text.hashCode()}"

    private fun getFromRedis(key: String): String? {
        return try {
            jedisPool.resource.use { it.get(key) }
        } catch (e: Exception) {
            logger.warn("Redis get failed, skip cache: {}", e.message)
            null
        }
    }

    private fun putToRedis(key: String, value: String, ttlSeconds: Long) {
        try {
            jedisPool.resource.use { jedis ->
                jedis.setex(key, ttlSeconds, value)
            }
        } catch (e: Exception) {
            logger.warn("Redis set failed, skip cache write: {}", e.message)
        }
    }

    /**
     * 记录 L3 缓存命中 / 未命中计数
     *
     * 存储在 Redis hash：cache:stats:{date}，保留 2 天
     * 不关联用户，仅用于监控仪表盘（通过 getCacheStats() 读取）
     */
    private fun trackCacheHit(isHit: Boolean) {
        try {
            val statsKey = "cache:stats:${java.time.LocalDate.now()}"
            jedisPool.resource.use { jedis ->
                jedis.hincrBy(statsKey, if (isHit) "hits" else "misses", 1)
                jedis.expire(statsKey, 172800L) // 2 天
            }
        } catch (e: Exception) {
            logger.warn("Failed to track cache hit stat: {}", e.message)
        }
    }

    /**
     * 入库优化记录
     *
     * 数据保护：
     * - pseudoUserId  已由外部完成 HMAC-SHA256 伪匿名化
     * - originalText  → AES-256-GCM 加密后 Base64 存储
     * - optimizedText → AES-256-GCM 加密后 Base64 存储
     * - mode 字段不入库（见 §4.1.1 第三层）
     */
    private suspend fun saveOptimizeRecord(
        pseudoUserId: String,
        originalText: String,
        optimizedText: String,
        processingTimeMs: Long
    ) {
        val record = OptimizeRecord(
            id                     = UUID.randomUUID().toString(),
            pseudoUserId           = pseudoUserId,
            encryptedOriginalText  = dataProtection.encryptField(originalText),
            encryptedOptimizedText = dataProtection.encryptField(optimizedText),
            processingTimeMs       = processingTimeMs,
            timestamp              = System.currentTimeMillis(),
            expiresAt              = dataProtection.optimizeRecordExpiresAt()
        )

        try {
            newSuspendedTransaction {
                OptimizeRecords.insert { row ->
                    row[OptimizeRecords.id]                = record.id
                    row[OptimizeRecords.pseudoUserId]      = record.pseudoUserId
                    row[OptimizeRecords.encryptedOrigText] = record.encryptedOriginalText
                    row[OptimizeRecords.encryptedOptText]  = record.encryptedOptimizedText
                    row[OptimizeRecords.processingTimeMs]  = record.processingTimeMs
                    row[OptimizeRecords.timestamp]         = record.timestamp
                    row[OptimizeRecords.expiresAt]         = record.expiresAt
                }
            }
        } catch (e: Exception) {
            // 入库失败不影响响应（记录日志、后续告警）
            logger.error("Failed to save optimize record: {}", e.message)
        }
    }

    /**
     * 聚合统计：按 mode + variant 分类计数
     *
     * 存储在 Redis hash：daily:stats:{date}
     * 仅记录汇总数量，不关联具体用户或文本（见 §4.1.1 第三层 / §11.3）
     */
    private suspend fun incrementDailyStats(mode: OptimizeMode, variant: AbVariant) {
        try {
            val today    = java.time.LocalDate.now().toString()
            val redisKey = "daily:stats:$today"
            val modeField = when (mode) {
                OptimizeMode.SIGN_REORDER -> "sign"
                OptimizeMode.NORMAL       -> "normal"
            }
            val variantField = "variant_${variant.name.lowercase()}"
            jedisPool.resource.use { jedis ->
                jedis.hincrBy(redisKey, modeField, 1)
                jedis.hincrBy(redisKey, "total", 1)
                jedis.hincrBy(redisKey, variantField, 1)   // A/B 统计
                jedis.expire(redisKey, 172800L)            // 保留 2 天（定时任务持久化到 DB）
            }
        } catch (e: Exception) {
            logger.warn("Failed to increment daily stats: {}", e.message)
        }
    }
}
