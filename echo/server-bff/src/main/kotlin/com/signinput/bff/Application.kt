package com.signinput.bff

import com.signinput.bff.model.ErrorDetail
import com.signinput.bff.model.ErrorResponse
import com.signinput.bff.plugins.configureDatabase
import com.signinput.bff.plugins.configureRouting
import com.signinput.bff.plugins.configureSecurity
import com.signinput.bff.service.DataProtectionService
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.plugins.callloging.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.plugins.statuspages.*
import io.ktor.server.response.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.json.Json
import org.koin.ktor.ext.inject
import org.slf4j.event.Level

fun main() {
    embeddedServer(
        factory = Netty,
        port = System.getenv("PORT")?.toIntOrNull() ?: 8080,
        host = "0.0.0.0",
        module = Application::module
    ).start(wait = true)
}

fun Application.module() {
    // ── 启动前校验：必需环境变量缺失时立即 fail-fast ───────────────
    validateRequiredEnvironmentVariables()

    // ── 序列化 ─────────────────────────────────────────────────────
    install(ContentNegotiation) {
        json(Json {
            prettyPrint = false
            isLenient = false
            ignoreUnknownKeys = true
            encodeDefaults = true
        })
    }

    // ── 请求日志（不打印请求体，避免敏感数据泄漏）─────────────────
    install(CallLogging) {
        level = Level.INFO
        filter { call -> call.request.local.uri.startsWith("/api") }
        format { call ->
            "[${call.response.status()}] ${call.request.local.method.value} ${call.request.local.uri}"
        }
    }

    // ── 全局错误处理 ───────────────────────────────────────────────
    install(StatusPages) {
        exception<BffException> { call, ex ->
            call.respond(
                ex.httpStatus,
                ErrorResponse(error = ErrorDetail(code = ex.errorCode, message = ex.message ?: "Unknown error"))
            )
        }
        exception<Throwable> { call, ex ->
            application.log.error("Unhandled exception", ex)
            call.respond(
                io.ktor.http.HttpStatusCode.InternalServerError,
                ErrorResponse(error = ErrorDetail(code = "SYS_001", message = "服务内部错误，请稍后重试"))
            )
        }
    }

    // ── 插件加载顺序：DI → Database → Security → Routing ─────────
    configureDependencyInjection()
    configureDatabase()
    configureSecurity()
    configureRouting()

    // ── 启动数据保护定时清理任务（每 24 小时）─────────────────────
    // 延迟 1 小时后首次执行，随后每 24 小时清理过期的 OptimizeRecord 和 AuditLog
    val dataProtection: DataProtectionService by inject()
    val cleanupScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    dataProtection.startPeriodicCleanup(cleanupScope, intervalHours = 24)
    log.info("DataProtection periodic cleanup registered (interval=24h)")
}

/**
 * 启动前校验必需环境变量
 *
 * - 任意必需变量缺失时抛出 IllegalStateException，阻止应用启动
 * - JWT_SECRET 还需满足长度 >= 32 字符，防止弱密钥被用于 HMAC256
 */
private fun Application.validateRequiredEnvironmentVariables() {
    val required = listOf(
        "JWT_SECRET"        to "JWT 签名密钥（建议 openssl rand -base64 64 生成）",
        "DB_URL"            to "PostgreSQL 数据库连接 URL",
        "DB_USER"           to "PostgreSQL 用户名",
        "DB_PASSWORD"       to "PostgreSQL 密码",
        "DATA_HMAC_SECRET"  to "数据保护 HMAC 密钥",
        "DATA_AES_KEY"      to "数据保护 AES 密钥"
    )

    val missing = required.filter { (key, _) ->
        System.getenv(key).isNullOrBlank()
    }

    if (missing.isNotEmpty()) {
        val details = missing.joinToString("\n") { (key, desc) -> "  - $key：$desc" }
        throw IllegalStateException(
            "BFF 启动失败：以下必需环境变量未配置：\n$details\n" +
            "请在部署环境中配置上述变量后重启服务。"
        )
    }

    // JWT Secret 强度校验（至少 32 字符）
    val jwtSecret = System.getenv("JWT_SECRET") ?: ""
    if (jwtSecret.length < 32) {
        throw IllegalStateException(
            "BFF 启动失败：JWT_SECRET 强度不足（当前 ${jwtSecret.length} 字符，要求 ≥ 32）。\n" +
            "建议使用 openssl rand -base64 64 生成高熵密钥。"
        )
    }

    log.info("Environment variables validated successfully")
}
