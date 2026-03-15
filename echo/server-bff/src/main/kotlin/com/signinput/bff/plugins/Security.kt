package com.signinput.bff.plugins

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.signinput.bff.InvalidTokenException
import com.signinput.bff.TokenExpiredException
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*

const val JWT_AUTH = "jwt-auth"

/**
 * JWT 认证配置（见架构 §3 /user JWT Auth 说明）
 *
 * - Secret / Issuer / Audience 全部从环境变量注入（application.conf）
 * - Token 校验失败统一返回 AUTH_001 / AUTH_002 错误码（见 Exceptions.kt）
 */
fun Application.configureSecurity() {
    val jwtSecret   = environment.config.property("jwt.secret").getString()
    val jwtIssuer   = environment.config.property("jwt.issuer").getString()
    val jwtAudience = environment.config.property("jwt.audience").getString()
    val jwtRealm    = environment.config.property("jwt.realm").getString()

    // 防御性校验（理论上 validateRequiredEnvironmentVariables 已保证，此处作为双重保障）
    check(jwtSecret.isNotBlank()) {
        "jwt.secret 为空，JWT 认证无法启动。请检查环境变量 JWT_SECRET 是否正确配置。"
    }
    check(jwtSecret.length >= 32) {
        "jwt.secret 强度不足（${jwtSecret.length} 字符），要求 ≥ 32 字符。"
    }

    val algorithm = Algorithm.HMAC256(jwtSecret)
    val verifier  = JWT.require(algorithm)
        .withIssuer(jwtIssuer)
        .withAudience(jwtAudience)
        .build()

    install(Authentication) {
        jwt(JWT_AUTH) {
            realm = jwtRealm
            verifier(verifier)

            validate { credential ->
                // token 有效且携带 userId claim 则通过
                val userId = credential.payload.getClaim("userId").asString()
                if (!userId.isNullOrBlank()) {
                    JWTPrincipal(credential.payload)
                } else {
                    null
                }
            }

            challenge { _, _ ->
                // 区分 "过期" 和 "无效" 两种错误码
                val authHeader = call.request.headers["Authorization"] ?: ""
                if (authHeader.isBlank()) {
                    throw InvalidTokenException()
                }
                try {
                    val token = authHeader.removePrefix("Bearer ").trim()
                    verifier.verify(token)
                    throw InvalidTokenException()
                } catch (e: com.auth0.jwt.exceptions.TokenExpiredException) {
                    throw TokenExpiredException()
                } catch (_: Exception) {
                    throw InvalidTokenException()
                }
            }
        }
    }
}

/**
 * 从 JWT Principal 中安全提取 userId
 */
fun ApplicationCall.getUserId(): String {
    val principal = principal<JWTPrincipal>()
        ?: throw InvalidTokenException()
    return principal.payload.getClaim("userId").asString()
        ?: throw InvalidTokenException()
}
