package com.signinput.bff.service

import com.signinput.bff.AsrFailedException
import com.signinput.bff.AsrSessionTimeoutException
import com.signinput.bff.client.IflytekClient
import com.signinput.bff.client.VolcengineAsrClient
import com.signinput.bff.model.AsrErrorMessage
import com.signinput.bff.model.AsrFinalResult
import com.signinput.bff.model.AsrPartialResult
import io.ktor.server.websocket.*
import io.ktor.websocket.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.slf4j.LoggerFactory

enum class AsrProvider { IFLYTEK, VOLCENGINE }

sealed class UnifiedAsrResult {
    data class Partial(val text: String) : UnifiedAsrResult()
    data class Final(val text: String, val confidence: Double) : UnifiedAsrResult()
    data class Error(val message: String) : UnifiedAsrResult()
}

sealed class UnifiedAsrCommand {
    data class AudioFrame(val data: ByteArray) : UnifiedAsrCommand()
    object Stop : UnifiedAsrCommand()
}

/**
 * ASR 会话句柄，统一不同提供商的接口
 */
class AsrSessionHandle(
    val incoming: ReceiveChannel<UnifiedAsrResult>,
    val send: suspend (UnifiedAsrCommand) -> Unit,
    val close: () -> Unit
)

class AsrService(
    private val iflytekClient: IflytekClient,
    private val volcengineClient: VolcengineAsrClient? = null,
    private val sessionMaxMs: Long = 60_000L,
    private val defaultProvider: AsrProvider = AsrProvider.VOLCENGINE
) {
    private val logger = LoggerFactory.getLogger(AsrService::class.java)
    private val json = Json { encodeDefaults = true }

    suspend fun handleSession(session: DefaultWebSocketServerSession, userId: String) {
        try {
            withTimeout(sessionMaxMs) {
                runSession(session, userId)
            }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            logger.warn("ASR session timeout after {}ms", sessionMaxMs)
            sendErrorAndClose(session, 4003, "会话超时（最长 ${sessionMaxMs / 1000} 秒）")
            throw AsrSessionTimeoutException()
        } catch (e: AsrFailedException) {
            sendErrorAndClose(session, 4004, e.message ?: "服务端内部错误")
            throw e
        } catch (e: Exception) {
            logger.error("ASR session error: {}", e.message, e)
            sendErrorAndClose(session, 4004, "服务端内部错误")
            throw AsrFailedException(e.message ?: "语音识别失败")
        }
    }

    private suspend fun sendErrorAndClose(
        session: DefaultWebSocketServerSession,
        code: Int,
        message: String
    ) {
        try {
            session.send(Frame.Text(json.encodeToString(AsrErrorMessage(
                message = message,
                code = code
            ))))
            session.close(CloseReason(code.toShort(), message))
        } catch (e: Exception) {
            logger.warn("Failed to send error message: ${e.message}")
        }
    }

    private suspend fun openProviderSession(provider: AsrProvider): AsrSessionHandle {
        return when (provider) {
            AsrProvider.IFLYTEK -> {
                val (iIncoming, iSend) = iflytekClient.openSession()
                val mappedChannel = kotlinx.coroutines.channels.Channel<UnifiedAsrResult>(kotlinx.coroutines.channels.Channel.BUFFERED)
                CoroutineScope(Dispatchers.IO).launch {
                    for (result in iIncoming) {
                        val mapped = when (result) {
                            is IflytekClient.AsrResult.Partial -> UnifiedAsrResult.Partial(result.text)
                            is IflytekClient.AsrResult.Final -> UnifiedAsrResult.Final(result.text, result.confidence)
                            is IflytekClient.AsrResult.Error -> UnifiedAsrResult.Error(result.message)
                        }
                        mappedChannel.trySend(mapped)
                        if (mapped is UnifiedAsrResult.Final || mapped is UnifiedAsrResult.Error) break
                    }
                    mappedChannel.close()
                }
                AsrSessionHandle(
                    incoming = mappedChannel,
                    send = { cmd ->
                        when (cmd) {
                            is UnifiedAsrCommand.AudioFrame -> iSend(IflytekClient.AsrCommand.AudioFrame(cmd.data))
                            is UnifiedAsrCommand.Stop -> iSend(IflytekClient.AsrCommand.Stop)
                        }
                    },
                    close = { iflytekClient.closeSession() }
                )
            }
            AsrProvider.VOLCENGINE -> {
                val client = volcengineClient ?: throw AsrFailedException("火山引擎 ASR 未配置")
                val (vIncoming, vSend) = client.openSession()
                val mappedChannel = kotlinx.coroutines.channels.Channel<UnifiedAsrResult>(kotlinx.coroutines.channels.Channel.BUFFERED)
                CoroutineScope(Dispatchers.IO).launch {
                    for (result in vIncoming) {
                        val mapped = when (result) {
                            is VolcengineAsrClient.AsrResult.Partial -> UnifiedAsrResult.Partial(result.text)
                            is VolcengineAsrClient.AsrResult.Final -> UnifiedAsrResult.Final(result.text, result.confidence)
                            is VolcengineAsrClient.AsrResult.Error -> UnifiedAsrResult.Error(result.message)
                        }
                        mappedChannel.trySend(mapped)
                        if (mapped is UnifiedAsrResult.Final || mapped is UnifiedAsrResult.Error) break
                    }
                    mappedChannel.close()
                }
                AsrSessionHandle(
                    incoming = mappedChannel,
                    send = { cmd ->
                        when (cmd) {
                            is UnifiedAsrCommand.AudioFrame -> vSend(VolcengineAsrClient.AsrCommand.AudioFrame(cmd.data))
                            is UnifiedAsrCommand.Stop -> vSend(VolcengineAsrClient.AsrCommand.Stop)
                        }
                    },
                    close = { client.closeSession() }
                )
            }
        }
    }

    private suspend fun runSession(session: DefaultWebSocketServerSession, userId: String) {
        var provider = defaultProvider
        var audioStarted = false
        var handle = openProviderSession(provider)

        try {
            val forwardJob = CoroutineScope(Dispatchers.IO).launch {
                for (result in handle.incoming) {
                    when (result) {
                        is UnifiedAsrResult.Partial -> {
                            session.send(Frame.Text(
                                json.encodeToString(AsrPartialResult(text = result.text))
                            ))
                        }
                        is UnifiedAsrResult.Final -> {
                            session.send(Frame.Text(
                                json.encodeToString(AsrFinalResult(
                                    text = result.text,
                                    confidence = result.confidence
                                ))
                            ))
                            return@launch
                        }
                        is UnifiedAsrResult.Error -> {
                            logger.error("ASR provider error: {}", result.message)
                            throw AsrFailedException(result.message)
                        }
                    }
                }
            }

            for (frame in session.incoming) {
                when (frame) {
                    is Frame.Binary -> {
                        if (frame.data.size > 65536) {
                            sendErrorAndClose(session, 4002, "音频帧过大（${frame.data.size} > 64KB），格式错误")
                            return
                        }
                        if (!audioStarted) {
                            audioStarted = true
                            logger.debug("ASR audio started for user: ${userId.take(4)}***")
                        }
                        handle.send(UnifiedAsrCommand.AudioFrame(frame.data))
                    }
                    is Frame.Text -> {
                        val text = frame.readText()
                        if (text.contains("\"start\"")) {
                            try {
                                val jsonObj = Json.parseToJsonElement(text).jsonObject
                                val requestedProvider = jsonObj["provider"]?.jsonPrimitive?.content
                                if (requestedProvider != null) {
                                    val newProvider = when (requestedProvider.lowercase()) {
                                        "volcengine", "volcano" -> AsrProvider.VOLCENGINE
                                        "iflytek" -> AsrProvider.IFLYTEK
                                        else -> provider
                                    }
                                    if (newProvider != provider) {
                                        handle.close()
                                        provider = newProvider
                                        handle = openProviderSession(provider)
                                        logger.info("ASR provider switched to: {}", provider)
                                    }
                                }
                            } catch (_: Exception) { }
                            audioStarted = true
                            continue
                        }
                        if (text.contains("\"stop\"")) {
                            handle.send(UnifiedAsrCommand.Stop)
                            break
                        }
                    }
                    is Frame.Close -> break
                    else -> { }
                }
            }

            forwardJob.join()

        } finally {
            handle.close()
        }
    }
}
