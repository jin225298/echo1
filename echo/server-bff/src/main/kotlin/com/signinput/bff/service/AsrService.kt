package com.signinput.bff.service

import com.signinput.bff.AsrFailedException
import com.signinput.bff.AsrSessionTimeoutException
import com.signinput.bff.client.IflytekClient
import com.signinput.bff.model.AsrFinalResult
import com.signinput.bff.model.AsrPartialResult
import io.ktor.server.websocket.*
import io.ktor.websocket.*
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory

/**
 * ASR（语音识别）服务
 *
 * 业务流程（见架构 §6.2 WebSocket 定义）：
 *  1. 客户端建立 WebSocket 连接（JWT 已在路由层验证）
 *  2. 客户端持续发送 Binary Frame（PCM 16kHz 16bit 单声道，每帧 1280 bytes）
 *  3. 客户端发送 Text Frame {"action":"stop"} 表示录音结束
 *  4. 本服务将音频帧转发给讯飞 WebSocket API
 *  5. 收到讯飞部分识别结果 → 下发 partial 帧给客户端
 *  6. 收到讯飞最终结果    → 下发 final 帧给客户端，关闭连接
 *
 * 异常处理（见架构 §6.2 关闭码）：
 *   4001 - JWT Token 过期（由 Security 插件处理，不在此处）
 *   4002 - 音频格式错误
 *   4003 - 会话超时（讯飞限制 60 秒）
 *   4004 - 服务端内部错误
 */
class AsrService(
    private val iflytekClient: IflytekClient,
    private val sessionMaxMs: Long = 60_000L
) {
    private val logger = LoggerFactory.getLogger(AsrService::class.java)
    private val json   = Json { encodeDefaults = true }

    /**
     * 处理单次 ASR WebSocket 会话
     *
     * @param session 已建立的 Ktor WebSocket 服务端会话
     */
    suspend fun handleSession(session: DefaultWebSocketServerSession) {
        try {
            withTimeout(sessionMaxMs) {
                runSession(session)
            }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            logger.warn("ASR session timeout after {}ms", sessionMaxMs)
            session.close(
                CloseReason(4003, "会话超时（讯飞限制单次会话 60 秒）")
            )
            throw AsrSessionTimeoutException()
        } catch (e: AsrFailedException) {
            session.close(CloseReason(4004, e.message ?: "服务端内部错误"))
            throw e
        } catch (e: Exception) {
            logger.error("ASR session error: {}", e.message, e)
            session.close(CloseReason(4004, "服务端内部错误"))
            throw AsrFailedException(e.message ?: "语音识别失败")
        }
    }

    private suspend fun runSession(session: DefaultWebSocketServerSession) {
        // 与讯飞建立 WebSocket 连接，获取双向通道
        val (iflytekIncoming, iflytekSend) = iflytekClient.openSession()

        try {
            // ── 启动协程：接收讯飞结果 → 转发给客户端 ─────────────
            val forwardJob = kotlinx.coroutines.CoroutineScope(
                kotlinx.coroutines.Dispatchers.IO
            ).launch {
                for (iflytekFrame in iflytekIncoming) {
                    when (iflytekFrame) {
                        is IflytekClient.AsrResult.Partial -> {
                            session.send(
                                Frame.Text(
                                    json.encodeToString(AsrPartialResult(text = iflytekFrame.text))
                                )
                            )
                        }
                        is IflytekClient.AsrResult.Final -> {
                            session.send(
                                Frame.Text(
                                    json.encodeToString(
                                        AsrFinalResult(
                                            text       = iflytekFrame.text,
                                            confidence = iflytekFrame.confidence
                                        )
                                    )
                                )
                            )
                            // 收到最终结果，结束循环
                            return@launch
                        }
                        is IflytekClient.AsrResult.Error -> {
                            logger.error("Iflytek error: {}", iflytekFrame.message)
                            throw AsrFailedException(iflytekFrame.message)
                        }
                    }
                }
            }

            // ── 接收客户端帧 → 转发给讯飞 ────────────────────────
            for (frame in session.incoming) {
                when (frame) {
                    is Frame.Binary -> {
                        // 校验音频帧大小（每帧 1280 bytes，容错 ±20%）
                        if (frame.data.size > 2048) {
                            session.close(CloseReason(4002, "音频帧过大，格式错误"))
                            return
                        }
                        iflytekSend(IflytekClient.AsrCommand.AudioFrame(frame.data))
                    }
                    is Frame.Text -> {
                        val text = frame.readText()
                        if (text.contains("\"stop\"")) {
                            // 客户端发送停止信号，通知讯飞结束
                            iflytekSend(IflytekClient.AsrCommand.Stop)
                            break
                        }
                    }
                    is Frame.Close -> break
                    else -> { /* 忽略 ping/pong */ }
                }
            }

            // 等待转发协程完成
            forwardJob.join()

        } finally {
            iflytekClient.closeSession()
        }
    }
}
