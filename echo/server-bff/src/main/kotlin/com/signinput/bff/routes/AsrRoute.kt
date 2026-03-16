package com.signinput.bff.routes

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.signinput.bff.InvalidTokenException
import com.signinput.bff.TokenExpiredException
import com.signinput.bff.model.AsrConnectedMessage
import com.signinput.bff.service.AsrService
import io.ktor.server.application.*
import io.ktor.server.routing.*
import io.ktor.server.websocket.*
import io.ktor.websocket.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.koin.ktor.ext.inject
import org.slf4j.LoggerFactory

/**
 * 语音识别 WebSocket 路由
 *
 * 接口定义（见架构 §6.2，v1.3 修复 P0:Q13）：
 *   WebSocket /api/v1/asr
 *   Token 传递方式（二选一）：
 *     1. Authorization: Bearer <JWT>（HTTP Upgrade 阶段携带，标准方式）
 *     2. Sec-WebSocket-Protocol: bearer.<JWT>（子协议方式，兼容客户端）
 *
 * 握手示例：
 *   GET /api/v1/asr HTTP/1.1
 *   Upgrade: websocket
 *   Sec-WebSocket-Protocol: bearer.eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9...
 *
 * 消息协议：
 *   客户端 → 服务端：
 *     - Binary Frame: PCM 16kHz 16bit 单声道音频数据
 *     - Text Frame {"action":"start"}: 开始会话（可选）
 *     - Text Frame {"action":"stop"}: 结束录音
 *   服务端 → 客户端：
 *     - {"type":"connected"}: 连接确认（v1.3 新增）
 *     - {"type":"partial","text":"..."}: 部分识别结果
 *     - {"type":"final","text":"...","confidence":0.95}: 最终结果
 *     - {"type":"error","message":"...","code":4002}: 错误消息
 *
 * 关闭码（见架构 §6.2）：
 *   4001 - JWT Token 过期
 *   4002 - 音频格式错误
 *   4003 - 会话超时（讯飞限制 60 秒）
 *   4004 - 服务端内部错误
 */
fun Route.asrRoute() {
    val asrService: AsrService by inject()
    val logger = LoggerFactory.getLogger("AsrRoute")

    webSocket("/asr") {
        // ── Token 认证（支持两种方式）────────────────────────────────
        val userId = try {
            authenticateWebSocket(call)
        } catch (e: TokenExpiredException) {
            close(CloseReason(4001, "Token 已过期"))
            return@webSocket
        } catch (e: Exception) {
            logger.warn("WebSocket authentication failed: ${e.message}")
            close(CloseReason(4001, "认证失败：${e.message}"))
            return@webSocket
        }

        // ── 发送连接确认消息（v1.3 新增）──────────────────────────────
        val json = Json { encodeDefaults = true }
        send(Frame.Text(json.encodeToString(AsrConnectedMessage())))

        // ── 处理 ASR 会话────────────────────────────────────────────
        asrService.handleSession(this, userId)
    }
}

/**
 * WebSocket 认证
 *
 * 支持两种 Token 传递方式：
 * 1. Authorization Header（标准方式）
 * 2. Sec-WebSocket-Protocol Header（子协议方式，格式: bearer.<token>）
 */
private suspend fun authenticateWebSocket(call: ApplicationCall): String {
    val app = call.application
    val jwtSecret = app.environment.config.property("jwt.secret").getString()
    val jwtIssuer = app.environment.config.property("jwt.issuer").getString()
    val jwtAudience = app.environment.config.property("jwt.audience").getString()

    val algorithm = Algorithm.HMAC256(jwtSecret)
    val verifier = JWT.require(algorithm)
        .withIssuer(jwtIssuer)
        .withAudience(jwtAudience)
        .build()

    // 方式 1: 从 Authorization Header 获取
    val authHeader = call.request.headers["Authorization"]
    val tokenFromAuthHeader = authHeader
        ?.removePrefix("Bearer ")
        ?.trim()
        ?.takeIf { it.isNotBlank() }

    // 方式 2: 从 Sec-WebSocket-Protocol Header 获取
    val wsProtocol = call.request.headers["Sec-WebSocket-Protocol"]
    val tokenFromProtocol = wsProtocol
        ?.split(",")
        ?.map { it.trim() }
        ?.find { it.startsWith("bearer.") }
        ?.removePrefix("bearer.")
        ?.trim()

    // 优先使用 Authorization Header，其次使用 Sec-WebSocket-Protocol
    val token = tokenFromAuthHeader ?: tokenFromProtocol
        ?: throw InvalidTokenException()

    // 验证 Token
    return try {
        val decoded = verifier.verify(token)
        val userId = decoded.getClaim("userId").asString()
        if (userId.isNullOrBlank()) {
            throw InvalidTokenException()
        }
        userId
    } catch (e: com.auth0.jwt.exceptions.TokenExpiredException) {
        throw TokenExpiredException()
    } catch (e: Exception) {
        throw InvalidTokenException()
    }
}
