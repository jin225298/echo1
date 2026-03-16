package com.signinput.bff.plugins

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.ktor.server.application.*
import org.jetbrains.exposed.sql.Database
import org.jetbrains.exposed.sql.SchemaUtils
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.Table
// long() is defined in Table itself, no extra import needed

// ── Exposed 表定义 ──────────────────────────────────────────────────

/**
 * 优化记录表（字段级加密 + 伪匿名化，见架构 §4.1.1）
 *
 * 说明：
 * - pseudoUserId        HMAC-SHA256(userId, server_secret)
 * - encryptedOrigText   AES-256-GCM 加密后 Base64
 * - encryptedOptText    AES-256-GCM 加密后 Base64
 * - mode 字段已删除（§4.1.1 第三层）
 * - expiresAt           Unix 时间戳（毫秒），保留 30 天后由 pg_cron 清理
 */
object OptimizeRecords : Table("optimize_records") {
    val id                   = varchar("id", 36)
    val pseudoUserId         = varchar("pseudo_user_id", 64).index()
    val encryptedOrigText    = text("encrypted_original_text")
    val encryptedOptText     = text("encrypted_optimized_text")
    val processingTimeMs     = long("processing_time_ms")
    val timestamp            = long("timestamp").index()
    val expiresAt            = long("expires_at").index()

    override val primaryKey = PrimaryKey(id)
}

/**
 * 审计日志表（IP 脱敏，见架构 §4.1.1）
 */
object AuditLogs : Table("audit_logs") {
    val id           = varchar("id", 36)
    val pseudoUserId = varchar("pseudo_user_id", 64).index()
    val action       = varchar("action", 64)
    val maskedIp     = varchar("masked_ip", 32)
    val timestamp    = long("timestamp").index()
    val details      = text("details")    // JSONB 内容（不含用户输入）

    override val primaryKey = PrimaryKey(id)
}

/**
 * 每日聚合统计表（替代 mode 字段，不关联用户，见架构 §4.1.1）
 */
object DailyUsageStatsTable : Table("daily_usage_stats") {
    val date                 = varchar("date", 10)   // "2026-03-14"
    val totalOptimizeCount   = integer("total_optimize_count")
    val signReorderCount     = integer("sign_reorder_count")
    val normalCount          = integer("normal_count")
    val avgProcessingTimeMs  = long("avg_processing_time_ms")

    override val primaryKey = PrimaryKey(date)
}

/**
 * 用户表
 */
object Users : Table("users") {
    val id        = varchar("id", 36)
    val deviceId  = varchar("device_id", 128).uniqueIndex()
    val createdAt = long("created_at")

    override val primaryKey = PrimaryKey(id)
}

// ── 数据库初始化 ────────────────────────────────────────────────────

fun Application.configureDatabase() {
    val dbUrl      = environment.config.property("database.url").getString()
    val dbUser     = environment.config.property("database.user").getString()
    val dbPassword = environment.config.property("database.password").getString()
    val maxPool    = environment.config.propertyOrNull("database.maxPoolSize")
        ?.getString()?.toIntOrNull() ?: 10

    val hikariConfig = HikariConfig().apply {
        jdbcUrl         = dbUrl
        username        = dbUser
        password        = dbPassword
        driverClassName = "org.postgresql.Driver"
        maximumPoolSize = maxPool
        isAutoCommit    = false
        transactionIsolation = "TRANSACTION_REPEATABLE_READ"
        validate()
    }

    val dataSource = HikariDataSource(hikariConfig)
    Database.connect(dataSource)

    // 自动创建表（仅在开发 / 测试环境使用；生产环境应使用 Flyway/Liquibase）
    transaction {
        SchemaUtils.createMissingTablesAndColumns(
            OptimizeRecords,
            AuditLogs,
            DailyUsageStatsTable,
            Users
        )
    }

    log.info("Database connected. Pool size: $maxPool")
}
