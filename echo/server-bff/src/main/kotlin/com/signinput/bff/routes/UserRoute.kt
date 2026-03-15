package com.signinput.bff.routes

import com.signinput.bff.InvalidParamException
import com.signinput.bff.model.TokenRefreshResponse
import com.signinput.bff.model.UserRegisterRequest
import com.signinput.bff.model.UserRegisterResponse
import com.signinput.bff.plugins.JWT_AUTH
import com.signinput.bff.plugins.Users
import com.signinput.bff.plugins.getUserId
import com.signinput.bff.util.JwtUtil
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.select
import org.jetbrains.exposed.sql.transactions.experimental.newSuspendedTransaction
import org.slf4j.LoggerFactory
import java.util.UUID

/**
 * 用户管理路由
 *
 * 接口定义（见架构 §6.3）：
 *   POST /api/v1/user/register  无需认证（设备首次注册时调用）
 *   POST /api/v1/user/refresh   需要有效 JWT（Token 续期）
 *
 * 注册请求体：{ device_id, preferences? }
 * 注册响应体：{ user_id, jwt_token }
 *
 * 刷新请求体：无（从 Authorization Bearer Token 中提取 userId）
 * 刷新响应体：{ jwt_token }
 *
 * 说明：
 * - MVP 阶段采用设备 ID 注册，不收集手机号 / 邮箱等身份信息
 * - JWT 中仅携带 userId，不携带设备 ID（减少关联风险）
 * - /refresh 端点要求 Token 仍在有效期内，完全过期须重新调用 /register
 */
fun Route.userRoute() {
    val logger = LoggerFactory.getLogger("UserRoute")

    route("/user") {

        post("/register") {
            val request = try {
                call.receive<UserRegisterRequest>()
            } catch (e: Exception) {
                throw InvalidParamException("请求体格式错误：${e.message}")
            }

            // 参数校验
            if (request.deviceId.isBlank()) {
                throw InvalidParamException("device_id 不能为空")
            }
            if (request.deviceId.length > 128) {
                throw InvalidParamException("device_id 长度不能超过 128 字符")
            }

            val jwtSecret   = call.application.environment.config.property("jwt.secret").getString()
            val jwtIssuer   = call.application.environment.config.property("jwt.issuer").getString()
            val jwtAudience = call.application.environment.config.property("jwt.audience").getString()
            val expireSeconds = call.application.environment.config
                .propertyOrNull("jwt.expireSeconds")?.getString()?.toLongOrNull() ?: 86400L

            // 查找或创建用户（幂等注册）
            val userId = newSuspendedTransaction {
                val existing = Users
                    .select { Users.deviceId eq request.deviceId }
                    .firstOrNull()

                if (existing != null) {
                    existing[Users.id]
                } else {
                    val newId = UUID.randomUUID().toString()
                    Users.insert {
                        it[id]        = newId
                        it[deviceId]  = request.deviceId
                        it[createdAt] = System.currentTimeMillis()
                    }
                    logger.info("New user registered: id={}", newId)
                    newId
                }
            }

            val token = JwtUtil.sign(
                userId        = userId,
                secret        = jwtSecret,
                issuer        = jwtIssuer,
                audience      = jwtAudience,
                expireSeconds = expireSeconds
            )

            call.respond(
                HttpStatusCode.OK,
                UserRegisterResponse(userId = userId, jwtToken = token)
            )
        }

        // Token 续期端点：需要当前 Token 仍在有效期内
        authenticate(JWT_AUTH) {
            post("/refresh") {
                val userId = call.getUserId()

                val jwtSecret   = call.application.environment.config.property("jwt.secret").getString()
                val jwtIssuer   = call.application.environment.config.property("jwt.issuer").getString()
                val jwtAudience = call.application.environment.config.property("jwt.audience").getString()
                val expireSeconds = call.application.environment.config
                    .propertyOrNull("jwt.expireSeconds")?.getString()?.toLongOrNull() ?: 86400L

                val newToken = JwtUtil.sign(
                    userId        = userId,
                    secret        = jwtSecret,
                    issuer        = jwtIssuer,
                    audience      = jwtAudience,
                    expireSeconds = expireSeconds
                )

                logger.info("Token refreshed for userId={}", userId)

                call.respond(
                    HttpStatusCode.OK,
                    TokenRefreshResponse(jwtToken = newToken)
                )
            }
        }
    }
}

