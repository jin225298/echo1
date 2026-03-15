package com.signinput.bff.routes

import com.signinput.bff.plugins.JWT_AUTH
import com.signinput.bff.service.AsrService
import io.ktor.server.auth.*
import io.ktor.server.routing.*
import io.ktor.server.websocket.*
import org.koin.ktor.ext.inject

/**
 * 语音识别 WebSocket 路由
 *
 * 接口定义（见架构 §6.2，v1.2 重写修复 P0:Q13）：
 *   WebSocket /api/v1/asr
 *   Authorization: Bearer <JWT>（HTTP Upgrade 阶段携带）
 *
 * 握手：
 *   GET /api/v1/asr HTTP/1.1
 *   Upgrade: websocket
 *   Authorization: Bearer <JWT>
 *
 * 关闭码（见架构 §6.2）：
 *   4001 - JWT Token 过期（由 Security 插件处理）
 *   4002 - 音频格式错误
 *   4003 - 会话超时（讯飞限制 60 秒）
 *   4004 - 服务端内部错误
 *
 * 注意：WebSocket 升级请求的 JWT 验证在路由层通过 authenticate 完成，
 *       后续帧交换不再做 Token 验证（见 §6.2 JWT Token 中途过期处理）。
 */
fun Route.asrRoute() {
    val asrService: AsrService by inject()

    authenticate(JWT_AUTH) {
        webSocket("/asr") {
            asrService.handleSession(this)
        }
    }
}
