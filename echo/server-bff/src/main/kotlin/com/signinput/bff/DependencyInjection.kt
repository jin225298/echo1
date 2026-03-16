package com.signinput.bff

import com.signinput.bff.client.IflytekClient
import com.signinput.bff.client.QwenClient
import com.signinput.bff.client.VolcengineAsrClient
import com.signinput.bff.service.AsrProvider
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

fun Application.configureDependencyInjection() {
    val cfg = environment.config

    install(Koin) {
        modules(
            module {
                single<HttpClient> {
                    HttpClient(OkHttp) {
                        install(ContentNegotiation) {
                            json(Json {
                                ignoreUnknownKeys = true
                                encodeDefaults = true
                            })
                        }
                        install(io.ktor.client.plugins.websocket.WebSockets)
                    }
                }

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

                single<DataProtectionService> {
                    val hmacSecret = cfg.property("dataProtection.hmacSecret").getString()
                    val aesKey     = cfg.property("dataProtection.aesKey").getString()
                    DataProtectionService(hmacSecret, aesKey)
                }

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

                // 火山引擎 ASR 客户端（可选，配置了 accessKey 才启用）
                single<VolcengineAsrClient?> {
                    val accessKey = cfg.propertyOrNull("volcengine.accessKey")?.getString()
                    val appKey = cfg.propertyOrNull("volcengine.appKey")?.getString()
                    if (!accessKey.isNullOrBlank() && !appKey.isNullOrBlank()) {
                        VolcengineAsrClient(
                            httpClient = get(),
                            appKey     = appKey,
                            accessKey  = accessKey,
                            resourceId = cfg.propertyOrNull("volcengine.resourceId")?.getString()
                                ?: "volc.seedasr.sauc.duration",
                            wsUrl      = cfg.propertyOrNull("volcengine.wsUrl")?.getString()
                                ?: "wss://openspeech.bytedance.com/api/v3/sauc/bigmodel"
                        )
                    } else {
                        null
                    }
                }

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
                    val defaultProviderStr = cfg.propertyOrNull("asr.defaultProvider")?.getString() ?: "volcengine"
                    val defaultProvider = when (defaultProviderStr.lowercase()) {
                        "volcengine", "volcano" -> AsrProvider.VOLCENGINE
                        "iflytek" -> AsrProvider.IFLYTEK
                        else -> AsrProvider.VOLCENGINE
                    }
                    AsrService(
                        iflytekClient    = get(),
                        volcengineClient = get(),
                        sessionMaxMs     = cfg.propertyOrNull("asr.sessionMaxMs")
                            ?.getString()?.toLongOrNull() ?: 60_000L,
                        defaultProvider  = defaultProvider
                    )
                }
            }
        )
    }
}
