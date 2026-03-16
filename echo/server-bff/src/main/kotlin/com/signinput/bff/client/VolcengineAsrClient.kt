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
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * 火山引擎大模型流式语音识别 WebSocket 客户端
 *
 * 协议：二进制 WebSocket，4字节 header + payload_size + payload
 * 文档：https://www.volcengine.com/docs/6561/1354869
 *
 * 鉴权：HTTP Header 方式（X-Api-App-Key / X-Api-Access-Key / X-Api-Resource-Id）
 * 音频格式：PCM 16kHz 16bit 单声道
 */
class VolcengineAsrClient(
    private val httpClient: HttpClient,
    private val appKey: String,
    private val accessKey: String,
    private val resourceId: String = "volc.seedasr.sauc.duration",
    private val wsUrl: String = "wss://openspeech.bytedance.com/api/v3/sauc/bigmodel"
) {
    private val logger = LoggerFactory.getLogger(VolcengineAsrClient::class.java)
    private val wsScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    @Volatile private var activeResultChannel: Channel<AsrResult>? = null
    @Volatile private var activeCommandChannel: Channel<AsrCommand>? = null

    sealed class AsrCommand {
        data class AudioFrame(val data: ByteArray) : AsrCommand()
        object Stop : AsrCommand()
    }

    sealed class AsrResult {
        data class Partial(val text: String) : AsrResult()
        data class Final(val text: String, val confidence: Double) : AsrResult()
        data class Error(val message: String) : AsrResult()
    }

    suspend fun openSession(): Pair<ReceiveChannel<AsrResult>, suspend (AsrCommand) -> Unit> {
        val resultCh = Channel<AsrResult>(Channel.BUFFERED)
        val commandCh = Channel<AsrCommand>(Channel.BUFFERED)

        activeResultChannel = resultCh
        activeCommandChannel = commandCh

        val connectId = UUID.randomUUID().toString()
        logger.info("Opening Volcengine session: connectId={}", connectId)

        wsScope.launch {
            try {
                httpClient.webSocket(
                    urlString = wsUrl,
                    request = {
                        headers.append("X-Api-App-Key", appKey)
                        headers.append("X-Api-Access-Key", accessKey)
                        headers.append("X-Api-Resource-Id", resourceId)
                        headers.append("X-Api-Connect-Id", connectId)
                    }
                ) {
                    logger.info("Volcengine WebSocket connected, sending full client request")
                    sendFullClientRequest()

                    val firstResponse = incoming.receive()
                    if (firstResponse is Frame.Binary) {
                        logger.info("Volcengine first response received")
                        parseServerResponse(firstResponse.data)?.let { resultCh.trySend(it) }
                    }

                    val receiveJob = launch {
                        for (frame in incoming) {
                            if (frame is Frame.Binary) {
                                val result = parseServerResponse(frame.data)
                                if (result != null) {
                                    resultCh.trySend(result)
                                    if (result is AsrResult.Final || result is AsrResult.Error) {
                                        break
                                    }
                                }
                            }
                        }
                    }

                    for (cmd in commandCh) {
                        when (cmd) {
                            is AsrCommand.AudioFrame -> sendAudioFrame(cmd.data, isLast = false)
                            is AsrCommand.Stop -> {
                                logger.info("Received Stop command, sending final audio frame")
                                sendAudioFrame(ByteArray(0), isLast = true)
                                break
                            }
                        }
                    }

                    receiveJob.join()
                    logger.info("Volcengine session completed normally")
                }
            } catch (e: Exception) {
                logger.error("Volcengine WebSocket session error: {}", e.message, e)
                resultCh.trySend(AsrResult.Error(e.message ?: "火山引擎 WebSocket 连接异常"))
            } finally {
                resultCh.close()
                logger.info("Volcengine session closed")
            }
        }

        return Pair(resultCh, { cmd -> commandCh.send(cmd) })
    }

    fun closeSession() {
        // 安全关闭：先关闭命令通道，让WebSocket会话自然结束
        try {
            activeCommandChannel?.close()
        } catch (_: Exception) {}
        // 不主动关闭resultChannel，让WebSocket会话结束时自然关闭
        activeResultChannel = null
        activeCommandChannel = null
    }

    // ── 二进制协议构建 ──────────────────────────────────────────────────

    private suspend fun DefaultClientWebSocketSession.sendFullClientRequest() {
        val payload = buildJsonObject {
            put("user", buildJsonObject {
                put("uid", "echo-bff-user")
            })
            put("audio", buildJsonObject {
                put("format", "pcm")
                put("rate", 16000)
                put("bits", 16)
                put("channel", 1)
                put("codec", "raw")
            })
            put("request", buildJsonObject {
                put("model_name", "bigmodel")
                put("enable_itn", true)
                put("enable_punc", true)
                put("enable_ddc", true)
                put("result_type", "full")
                put("show_utterances", true)
            })
        }.toString()

        val compressedPayload = gzipCompress(payload.toByteArray())

        val header = buildHeader(
            msgType = MSG_TYPE_FULL_CLIENT_REQUEST,
            msgFlags = 0x00,
            serialization = SERIAL_JSON,
            compression = COMPRESS_GZIP
        )

        val frame = ByteBuffer.allocate(4 + 4 + compressedPayload.size)
        frame.put(header)
        frame.putInt(compressedPayload.size)
        frame.put(compressedPayload)

        send(Frame.Binary(true, frame.array()))
    }

    private suspend fun DefaultClientWebSocketSession.sendAudioFrame(
        data: ByteArray,
        isLast: Boolean
    ) {
        val flags = if (isLast) 0x02 else 0x00
        val compressedAudio = if (data.isNotEmpty()) gzipCompress(data) else gzipCompress(ByteArray(0))

        val header = buildHeader(
            msgType = MSG_TYPE_AUDIO_ONLY,
            msgFlags = flags,
            serialization = SERIAL_NONE,
            compression = COMPRESS_GZIP
        )

        val frame = ByteBuffer.allocate(4 + 4 + compressedAudio.size)
        frame.put(header)
        frame.putInt(compressedAudio.size)
        frame.put(compressedAudio)

        send(Frame.Binary(true, frame.array()))
    }

    // ── 响应解析 ────────────────────────────────────────────────────────

    private fun parseServerResponse(data: ByteArray): AsrResult? {
        if (data.size < 4) return null

        val byte1 = data[1].toInt() and 0xFF
        val msgType = (byte1 shr 4) and 0x0F
        val msgFlags = byte1 and 0x0F

        val byte2 = data[2].toInt() and 0xFF
        val compression = byte2 and 0x0F

        return when (msgType) {
            0x09 -> parseFullServerResponse(data, msgFlags, compression)
            0x0F -> parseErrorResponse(data)
            else -> {
                logger.debug("Unknown message type: 0x{}", Integer.toHexString(msgType))
                null
            }
        }
    }

    private fun parseFullServerResponse(data: ByteArray, msgFlags: Int, compression: Int): AsrResult? {
        try {
            var offset = 4

            if (msgFlags and 0x01 != 0) {
                offset += 4
            }

            if (offset + 4 > data.size) return null
            val payloadSize = ByteBuffer.wrap(data, offset, 4).int
            offset += 4

            if (offset + payloadSize > data.size) return null
            val payloadBytes = data.copyOfRange(offset, offset + payloadSize)

            val jsonBytes = if (compression == COMPRESS_GZIP) {
                gzipDecompress(payloadBytes)
            } else {
                payloadBytes
            }

            val jsonStr = String(jsonBytes, Charsets.UTF_8)
            // 调试日志：记录火山引擎原始响应
            logger.info("Volcengine raw response: msgFlags={}, json={}", msgFlags, jsonStr)
            
            val obj = Json.parseToJsonElement(jsonStr).jsonObject

            val result = obj["result"]?.jsonObject ?: return null
            val text = result["text"]?.jsonPrimitive?.content ?: return null

            if (text.isBlank()) return null

            val isLast = (msgFlags and 0x02 != 0) || (msgFlags and 0x03 == 0x03)
            
            logger.info("Volcengine parsed: text={}, isLast={}", text, isLast)

            return if (isLast) {
                AsrResult.Final(text, 0.92)
            } else {
                AsrResult.Partial(text)
            }
        } catch (e: Exception) {
            logger.error("Failed to parse Volcengine response: {}", e.message)
            return null
        }
    }

    private fun parseErrorResponse(data: ByteArray): AsrResult {
        try {
            if (data.size < 12) {
                return AsrResult.Error("火山引擎返回未知错误")
            }

            val errorCode = ByteBuffer.wrap(data, 4, 4).int
            val msgSize = ByteBuffer.wrap(data, 8, 4).int

            val errorMsg = if (data.size >= 12 + msgSize) {
                String(data, 12, msgSize, Charsets.UTF_8)
            } else {
                "错误码: $errorCode"
            }

            return AsrResult.Error("火山引擎错误 [$errorCode]: $errorMsg")
        } catch (e: Exception) {
            return AsrResult.Error("火山引擎返回解析失败: ${e.message}")
        }
    }

    // ── 工具方法 ────────────────────────────────────────────────────────

    private fun buildHeader(
        msgType: Int,
        msgFlags: Int,
        serialization: Int,
        compression: Int
    ): ByteArray {
        return byteArrayOf(
            ((PROTOCOL_VERSION shl 4) or HEADER_SIZE).toByte(),
            ((msgType shl 4) or msgFlags).toByte(),
            ((serialization shl 4) or compression).toByte(),
            0x00
        )
    }

    private fun gzipCompress(data: ByteArray): ByteArray {
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write(data) }
        return bos.toByteArray()
    }

    private fun gzipDecompress(data: ByteArray): ByteArray {
        return GZIPInputStream(data.inputStream()).use { it.readBytes() }
    }

    companion object {
        private const val PROTOCOL_VERSION = 0x01
        private const val HEADER_SIZE = 0x01

        private const val MSG_TYPE_FULL_CLIENT_REQUEST = 0x01
        private const val MSG_TYPE_AUDIO_ONLY = 0x02

        private const val SERIAL_NONE = 0x00
        private const val SERIAL_JSON = 0x01

        private const val COMPRESS_GZIP = 0x01
    }
}
