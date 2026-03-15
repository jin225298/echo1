package com.signinput.bff

import com.signinput.bff.client.IflytekClient
import com.signinput.bff.client.QwenClient
import com.signinput.bff.service.AsrService
import com.signinput.bff.service.DataProtectionService
import com.signinput.bff.service.OptimizeService
import io.ktor.client.*
import io.ktor.client.engine.okhttp.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.plugins.websocket.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import kotlinx.serialization.json.Json
import org.koin.dsl.module
import org.koin.ktor.plugin.Koin
import redis.clients.jedis.JedisPool
import redis.clients.jedis.JedisPoolConfig

/**
 * Koin 依赖注入模块
 *
 * 注册所有服务和客户端的单例依赖：
 *   HttpClient → QwenClient / IflytekClient
 *   DataProtectionService（单例，持有加密密钥）
 *   OptimizeService → QwenClient + DataProtectionService + JedisPool
 *   AsrService → IflytekClient
 */
fun Application.configureDependencyInjection() {
    val cfg = environment.config

    install(Koin) {
        modules(
            module {
                // ── HTTP Client（共享）──────────────────────────────────
                single<HttpClient> {
                    HttpClient(OkHttp) {
                        install(ContentNegotiation) {
                            json(Json { ignoreUnknownKeys = true })
                        }
                        install(io.ktor.client.plugins.websocket.WebSockets)
                    }
                }

                // ── Redis 连接池 ─────────────────────────────────────────
                single<JedisPool> {
                    val host     = cfg.property("redis.host").getString()
                    val port     = cfg.propertyOrNull("redis.port")?.getString()?.toIntOrNull() ?: 6379
                    val password = cfg.propertyOrNull("redis.password")?.getString()

                    val poolConfig = JedisPoolConfig().apply {
                        maxTotal            = 20
                        maxIdle             = 10
                        minIdle             = 2
                        testOnBorrow        = true
                        testWhileIdle       = true
                    }

                    if (password.isNullOrBlank()) {
                        JedisPool(poolConfig, host, port)
                    } else {
                        JedisPool(poolConfig, host, port, 2000, password)
                    }
                }

                // ── 数据保护服务（持有加密密钥，单例）──────────────────────
                single<DataProtectionService> {
                    val hmacSecret = cfg.property("dataProtection.hmacSecret").getString()
                    val aesKey     = cfg.property("dataProtection.aesKey").getString()
                    DataProtectionService(hmacSecret, aesKey)
                }

                // ── 通义千问客户端 ──────────────────────────────────────
                single<QwenClient> {
                    QwenClient(
                        httpClient = get(),
                        apiKey     = cfg.property("qwen.apiKey").getString(),
                        baseUrl    = cfg.propertyOrNull("qwen.baseUrl")?.getString()
                            ?: "https://dashscope.aliyuncs.com/api/v1",
                        model      = cfg.propertyOrNull("qwen.model")?.getString() ?: "qwen-turbo",
                        timeoutMs  = cfg.propertyOrNull("qwen.timeoutMs")?.getString()?.toLongOrNull()
                            ?: 5000L
                    )
                }

                // ── 讯飞 WebSocket 客户端 ───────────────────────────────
                single<IflytekClient> {
                    IflytekClient(
                        httpClient = get(),
                        appId      = cfg.property("iflytek.appId").getString(),
                        apiKey     = cfg.property("iflytek.apiKey").getString(),
                        apiSecret  = cfg.property("iflytek.apiSecret").getString(),
                        wsUrl      = cfg.propertyOrNull("iflytek.wsUrl")?.getString()
                            ?: "wss://ws-api.xfyun.cn/v2/iat"
                    )
                }

                // ── 业务服务 ─────────────────────────────────────────────
                single<OptimizeService> {
                    OptimizeService(
                        qwenClient       = get(),
                        dataProtection   = get(),
                        jedisPool        = get(),
                        redisCacheTtlSeconds = cfg.propertyOrNull("redis.cacheTtlSeconds")
                            ?.getString()?.toLongOrNull() ?: 7200L
                    )
                }

                single<AsrService> {
                    AsrService(
                        iflytekClient = get(),
                        sessionMaxMs  = cfg.propertyOrNull("iflytek.sessionMaxMs")
                            ?.getString()?.toLongOrNull() ?: 60_000L
                    )
                }
            }
        )
    }
}
