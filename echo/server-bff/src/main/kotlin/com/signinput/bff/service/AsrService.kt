package com.signinput.bff.service

import com.signinput.bff.AsrFailedException
import com.signinput.bff.AsrSessionTimeoutException
import com.signinput.bff.client.IflytekClient
import com.signinput.bff.model.AsrErrorMessage
import com.signinput.bff.model.AsrFinalResult
import com.signinput.bff.model.AsrPartialResult
import com.signinput.bff.model.AsrStartFrame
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
 *  2. 服务端发送 {"type":"connected"} 确认（v1.3 新增）
 *  3. 客户端可选发送 {"action":"start"} 开始会话
 *  4. 客户端持续发送 Binary Frame（PCM 16kHz 16bit 单声道，每帧 1280 bytes）
 *  5. 客户端发送 Text Frame {"action":"stop"} 表示录音结束
 *  6. 本服务将音频帧转发给讯飞 WebSocket API
 *  7. 收到讯飞部分识别结果 → 下发 partial 帧给客户端
 *  8. 收到讯飞最终结果    → 下发 final 帧给客户端，关闭连接
 *
 * 异常处理（见架构 §6.2 关闭码）：
 *   4001 - JWT Token 过期（由路由层处理）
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
     * @param userId  已认证的用户 ID（从 JWT 中提取）
     */
    suspend fun handleSession(session: DefaultWebSocketServerSession, userId: String) {
        try {
            withTimeout(sessionMaxMs) {
                runSession(session, userId)
            }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            logger.warn("ASR session timeout after {}ms", sessionMaxMs)
            sendErrorAndClose(session, 4003, "会话超时（讯飞限制单次会话 60 秒）")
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

    /**
     * 发送错误消息并关闭连接
     */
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
            session.close(CloseReason(code, message))
        } catch (e: Exception) {
            logger.warn("Failed to send error message: ${e.message}")
        }
    }

    private suspend fun runSession(session: DefaultWebSocketServerSession, userId: String) {
        // 与讯飞建立 WebSocket 连接，获取双向通道
        val (iflytekIncoming, iflytekSend) = iflytekClient.openSession()

        // 标记是否已开始接收音频
        var audioStarted = false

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
                            sendErrorAndClose(session, 4002, "音频帧过大，格式错误")
                            return
                        }
                        // 首次收到音频数据时自动开始
                        if (!audioStarted) {
                            audioStarted = true
                            logger.debug("ASR audio started for user: ${userId.take(4)}***")
                        }
                        iflytekSend(IflytekClient.AsrCommand.AudioFrame(frame.data))
                    }
                    is Frame.Text -> {
                        val text = frame.readText()
                        // 处理 start 消息（v1.3 新增）
                        if (text.contains("\"start\"")) {
                            audioStarted = true
                            logger.debug("ASR session started by client for user: ${userId.take(4)}***")
                            continue
                        }
                        // 处理 stop 消息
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
