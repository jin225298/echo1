package com.signinput.bff.client

import io.ktor.client.*
import io.ktor.client.plugins.websocket.*
import io.ktor.websocket.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*
import org.slf4j.LoggerFactory
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import java.net.URLEncoder

/**
 * 讯飞 WebSocket ASR 客户端
 *
 * 见架构 §4.3 / §11.4：
 * - 集成方式：WebSocket API（非 SDK），零 SDK 依赖，无 ANR 风险
 * - 工时：6 天（v1.1 重估后，包含帧解析 + 重连 + 签名 + 弱网适配）
 *
 * 鉴权方式：HMAC-SHA256 签名 URL（讯飞 v2 鉴权规范）
 * 音频格式：PCM 16kHz 16bit 单声道，每帧 1280 bytes（40ms）
 *
 * 设计说明（M2 修正）：
 * - openSession() 在后台协程中建立 WebSocket，立即返回通道对，
 *   调用方可并发地接收结果帧和发送音频帧，不会阻塞等待 WS 完成。
 * - 每次 openSession() 创建全新通道，避免复用已关闭通道的问题。
 * - WebSocket 会话结束（正常或异常）后自动关闭 resultChannel，
 *   调用方的 for-in 循环会自然退出。
 */
class IflytekClient(
    private val httpClient: HttpClient,
    private val appId: String,
    private val apiKey: String,
    private val apiSecret: String,
    private val wsUrl: String = "wss://ws-api.xfyun.cn/v2/iat"
) {
    private val logger = LoggerFactory.getLogger(IflytekClient::class.java)

    // 独立协程作用域，生命周期与 IflytekClient 单例绑定
    private val wsScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    // ── 命令与结果 sealed class ─────────────────────────────────────

    sealed class AsrCommand {
        data class AudioFrame(val data: ByteArray) : AsrCommand()
        object Stop : AsrCommand()
    }

    sealed class AsrResult {
        data class Partial(val text: String) : AsrResult()
        data class Final(val text: String, val confidence: Double) : AsrResult()
        data class Error(val message: String) : AsrResult()
    }

    // 当前活跃会话的通道（每次 openSession 重新赋值）
    @Volatile private var activeResultChannel: Channel<AsrResult>? = null
    @Volatile private var activeCommandChannel: Channel<AsrCommand>? = null

    /**
     * 建立与讯飞的 WebSocket 会话
     *
     * 异步启动后台 WebSocket 协程，立即返回通道对，调用方可并发地：
     *   - 从 ReceiveChannel<AsrResult> 消费识别结果
     *   - 通过 sendFn 发送音频帧和停止信号
     *
     * WebSocket 会话结束（正常或异常）后，resultChannel 自动关闭，
     * 调用方的 for-in 循环可感知会话结束。
     *
     * @return Pair<接收结果通道, 发送命令函数>
     */
    suspend fun openSession(): Pair<ReceiveChannel<AsrResult>, suspend (AsrCommand) -> Unit> {
        // 每次创建新通道，避免复用已关闭通道
        val resultCh  = Channel<AsrResult>(Channel.BUFFERED)
        val commandCh = Channel<AsrCommand>(Channel.BUFFERED)

        activeResultChannel  = resultCh
        activeCommandChannel = commandCh

        val signedUrl = buildSignedUrl()

        // 在后台协程中运行 WebSocket 会话，openSession 立即返回
        wsScope.launch {
            try {
                httpClient.webSocket(signedUrl) {
                    // 发送首帧（讯飞要求第一帧携带业务参数）
                    sendFirstFrame()

                    // 启动接收协程：讯飞推送 → resultCh
                    val receiveJob = launch {
                        for (frame in incoming) {
                            if (frame is Frame.Text) {
                                parseIflytekFrame(frame.readText())?.let { result ->
                                    resultCh.trySend(result)
                                }
                            }
                        }
                    }

                    // 接收命令 → 转发给讯飞
                    for (cmd in commandCh) {
                        when (cmd) {
                            is AsrCommand.AudioFrame -> sendAudioFrame(cmd.data, isLast = false)
                            is AsrCommand.Stop       -> {
                                sendAudioFrame(ByteArray(0), isLast = true)
                                break
                            }
                        }
                    }

                    receiveJob.join()
                }
            } catch (e: Exception) {
                logger.error("Iflytek WebSocket session error: {}", e.message)
                resultCh.trySend(AsrResult.Error(e.message ?: "讯飞 WebSocket 连接异常"))
            } finally {
                // 确保 resultCh 关闭，让消费方的 for-in 循环可以退出
                resultCh.close()
            }
        }

        return Pair(resultCh, { cmd -> commandCh.send(cmd) })
    }

    /**
     * 关闭当前活跃的 ASR 会话
     *
     * 关闭 commandChannel（通知后台 WS 协程停止发送），
     * 同时关闭 resultChannel（通知消费方会话已结束）。
     */
    fun closeSession() {
        activeCommandChannel?.close()
        activeResultChannel?.close()
        activeResultChannel  = null
        activeCommandChannel = null
    }

    // ── 帧构建 ──────────────────────────────────────────────────────

    /**
     * 发送首帧（status=0，携带业务参数）
     */
    private suspend fun DefaultClientWebSocketSession.sendFirstFrame() {
        val firstFrame = buildJsonObject {
            put("common", buildJsonObject {
                put("app_id", appId)
            })
            put("business", buildJsonObject {
                put("language", "zh_cn")
                put("domain",   "iat")
                put("accent",   "mandarin")
                put("vad_eos",  10000)
                put("dwa",      "wpgs")  // 动态修正（边说边出结果）
            })
            put("data", buildJsonObject {
                put("status",   0)
                put("format",   "audio/L16;rate=16000")
                put("encoding", "raw")
                put("audio",    "")
            })
        }.toString()

        send(Frame.Text(firstFrame))
    }

    /**
     * 发送音频数据帧（status=1 中间帧，status=2 最终帧）
     */
    private suspend fun DefaultClientWebSocketSession.sendAudioFrame(
        data: ByteArray,
        isLast: Boolean
    ) {
        val status  = if (isLast) 2 else 1
        val encoded = if (data.isNotEmpty()) Base64.getEncoder().encodeToString(data) else ""

        val frame = buildJsonObject {
            put("data", buildJsonObject {
                put("status", status)
                put("format", "audio/L16;rate=16000")
                put("encoding", "raw")
                put("audio",  encoded)
            })
        }.toString()

        send(Frame.Text(frame))
    }

    // ── 响应解析 ────────────────────────────────────────────────────

    private fun parseIflytekFrame(raw: String): AsrResult? {
        return try {
            val obj  = Json.parseToJsonElement(raw).jsonObject
            val code = obj["code"]?.jsonPrimitive?.int ?: -1

            if (code != 0) {
                val errMsg = obj["message"]?.jsonPrimitive?.content ?: "讯飞返回错误码 $code"
                return AsrResult.Error(errMsg)
            }

            val data   = obj["data"]?.jsonObject ?: return null
            val status = data["status"]?.jsonPrimitive?.int ?: -1
            val result = data["result"]?.jsonObject

            val text = result?.let { extractText(it) } ?: return null
            if (text.isBlank()) return null

            return when (status) {
                1    -> AsrResult.Partial(text)          // 中间结果
                2    -> AsrResult.Final(text, 0.88)      // 最终结果
                else -> AsrResult.Partial(text)
            }
        } catch (e: Exception) {
            logger.error("Failed to parse iflytek frame: {}", e.message)
            null
        }
    }

    /**
     * 从讯飞结果对象中提取识别文本
     *
     * 讯飞 ws/v2 结果格式：result.ws[].cw[].w
     */
    private fun extractText(result: JsonObject): String {
        val wsList = result["ws"]?.jsonArray ?: return ""
        return wsList.joinToString("") { ws ->
            ws.jsonObject["cw"]?.jsonArray?.joinToString("") { cw ->
                cw.jsonObject["w"]?.jsonPrimitive?.content ?: ""
            } ?: ""
        }
    }

    // ── 签名 URL 构建（讯飞 v2 鉴权）────────────────────────────────

    /**
     * 构建带 HMAC-SHA256 签名的讯飞 WebSocket 连接 URL
     *
     * 见讯飞官方文档：https://www.xfyun.cn/doc/spark/Web.html
     */
    private fun buildSignedUrl(): String {
        val host = wsUrl.removePrefix("wss://").removePrefix("ws://")
            .substringBefore("/")
        val path = "/" + wsUrl.substringAfter("$host/", "")

        val date = DateTimeFormatter.RFC_1123_DATE_TIME
            .format(Instant.now().atZone(ZoneOffset.UTC))

        val signatureOrigin = "host: $host\ndate: $date\nGET $path HTTP/1.1"
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(apiSecret.toByteArray(), "HmacSHA256"))
        val signature = Base64.getEncoder()
            .encodeToString(mac.doFinal(signatureOrigin.toByteArray()))

        val authOrigin = "api_key=\"$apiKey\", algorithm=\"hmac-sha256\", " +
                "headers=\"host date request-line\", signature=\"$signature\""
        val authorization = Base64.getEncoder()
            .encodeToString(authOrigin.toByteArray())

        return "$wsUrl?authorization=${URLEncoder.encode(authorization, "UTF-8")}" +
                "&date=${URLEncoder.encode(date, "UTF-8")}" +
                "&host=${URLEncoder.encode(host, "UTF-8")}"
    }
}
