package com.signinput.bff.util

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import java.util.*

/**
 * JWT 签发工具
 *
 * - 算法：HMAC256
 * - Claim：userId
 * - 过期时间：从配置读取（默认 86400 秒 = 24 小时）
 */
object JwtUtil {

    /**
     * 签发 JWT Token
     *
     * @param userId        用户 ID（UUID）
     * @param secret        HMAC256 密钥（从环境变量注入）
     * @param issuer        签发方
     * @param audience      受众
     * @param expireSeconds 有效期（秒）
     */
    fun sign(
        userId: String,
        secret: String,
        issuer: String,
        audience: String,
        expireSeconds: Long = 86400L
    ): String {
        val now     = Date()
        val expires = Date(now.time + expireSeconds * 1000)

        return JWT.create()
            .withIssuer(issuer)
            .withAudience(audience)
            .withClaim("userId", userId)
            .withIssuedAt(now)
            .withExpiresAt(expires)
            .sign(Algorithm.HMAC256(secret))
    }
}
