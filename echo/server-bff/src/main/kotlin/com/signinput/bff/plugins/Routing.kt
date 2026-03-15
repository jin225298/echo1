package com.signinput.bff.plugins

import com.signinput.bff.routes.asrRoute
import com.signinput.bff.routes.optimizeRoute
import com.signinput.bff.routes.userRoute
import io.ktor.server.application.*
import io.ktor.server.routing.*
import io.ktor.server.websocket.*
import kotlin.time.Duration.Companion.seconds

/**
 * 路由配置
 *
 * API 列表（见架构 §6 / §12.1）：
 *   POST  /api/v1/optimize      语序优化（HTTP，JWT 认证）
 *   WSS   /api/v1/asr           语音识别（WebSocket，JWT 认证）
 *   POST  /api/v1/user/register 用户注册（HTTP，无需认证）
 */
fun Application.configureRouting() {
    install(WebSockets) {
        // 心跳间隔：30 秒
        pingPeriod = 30.seconds
        // 单帧最大大小：64 KB（音频帧 1280 bytes 远低于此限制）
        maxFrameSize = 65536L
        masking = false
    }

    routing {
        route("/api/v1") {
            optimizeRoute()
            asrRoute()
            userRoute()
        }
    }
}
