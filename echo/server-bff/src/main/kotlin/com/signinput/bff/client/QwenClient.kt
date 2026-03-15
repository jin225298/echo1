package com.signinput.bff.client

import com.signinput.bff.model.AbVariant
import com.signinput.bff.OptimizeServiceException
import com.signinput.bff.OptimizeTimeoutException
import com.signinput.bff.model.OptimizeMode
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.http.*
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory

/**
 * 通义千问（Qwen）API 客户端
 *
 * 见架构 §5 技术选型：语序优化使用通义千问 API
 *
 * - API Base：https://dashscope.aliyuncs.com/api/v1
 * - 超时：5000ms（见 application.conf）
 * - 接口说明：通过 Prompt 工程驱动，不同 mode 使用不同 Prompt 策略
 *
 * A/B 测试支持（架构 §2.1 / §11.3）：
 * - [AbVariant.A]：标准 Prompt（控制组）
 * - [AbVariant.B]：few-shot 增强 Prompt（实验组，验证示例注入效果）
 */
class QwenClient(
    private val httpClient: HttpClient,
    private val apiKey: String,
    private val baseUrl: String = "https://dashscope.aliyuncs.com/api/v1",
    private val model: String = "qwen-turbo",
    private val timeoutMs: Long = 5000L
) {
    private val logger = LoggerFactory.getLogger(QwenClient::class.java)
    private val json   = Json { ignoreUnknownKeys = true }

    data class OptimizeResult(
        val optimizedText: String,
        val confidence: Double
    )

    /**
     * 调用通义千问 API 执行语序优化
     *
     * @param text    待优化的手语/普通文本
     * @param mode    优化模式（SIGN_REORDER / NORMAL）
     * @param context 对话上下文（可选）
     * @param variant A/B 测试变体（默认 A，控制组）
     */
    suspend fun optimize(
        text: String,
        mode: OptimizeMode,
        context: String?,
        variant: AbVariant = AbVariant.A
    ): OptimizeResult {
        val prompt = buildPrompt(text, mode, context, variant)

        val requestBody = QwenRequest(
            model = model,
            input = QwenInput(
                messages = listOf(
                    QwenMessage(role = "system", content = SYSTEM_PROMPT),
                    QwenMessage(role = "user",   content = prompt)
                )
            ),
            parameters = QwenParameters(resultFormat = "message")
        )

        val response: QwenResponse = try {
            withTimeout(timeoutMs) {
                httpClient.post("$baseUrl/services/aigc/text-generation/generation") {
                    contentType(ContentType.Application.Json)
                    header("Authorization", "Bearer $apiKey")
                    setBody(requestBody)
                }.body()
            }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            logger.warn("Qwen API timeout after {}ms (variant={})", timeoutMs, variant)
            throw OptimizeTimeoutException()
        } catch (e: Exception) {
            logger.error("Qwen API error (variant={}): {}", variant, e.message)
            throw OptimizeServiceException("通义千问服务异常：${e.message}")
        }

        val content = response.output.choices
            .firstOrNull()
            ?.message
            ?.content
            ?.trim()
            ?: throw OptimizeServiceException("通义千问返回内容为空")

        return OptimizeResult(
            optimizedText = content,
            confidence    = 0.9  // 通义千问不返回置信度，固定为 0.9
        )
    }

    // ── Prompt 构建（支持 A/B 变体）────────────────────────────────

    /**
     * 根据 mode 和 A/B 变体构建 Prompt
     *
     * Variant A（控制组）：纯指令式 Prompt，简洁明了
     * Variant B（实验组）：few-shot 示例注入，引导模型理解手语语序规律
     */
    private fun buildPrompt(
        text: String,
        mode: OptimizeMode,
        context: String?,
        variant: AbVariant
    ): String {
        val contextPart = if (!context.isNullOrBlank()) "对话上下文：$context\n" else ""
        return when (mode) {
            OptimizeMode.SIGN_REORDER -> when (variant) {
                AbVariant.A ->
                    "${contextPart}请将以下手语语序输入转换为自然中文语序，只输出转换结果，不要解释：\n$text"
                AbVariant.B ->
                    "${contextPart}以下是手语语序转自然中文语序的示例：\n" +
                    "手语输入：我 医院 去  →  自然语序：我要去医院\n" +
                    "手语输入：他 苹果 吃  →  自然语序：他在吃苹果\n" +
                    "手语输入：饭 我 想 吃  →  自然语序：我想吃饭\n" +
                    "现在请将以下手语语序转换为自然中文语序，只输出转换结果：\n$text"
            }
            OptimizeMode.NORMAL -> when (variant) {
                AbVariant.A ->
                    "${contextPart}请润色以下文字，使其更自然流畅，只输出结果，不要解释：\n$text"
                AbVariant.B ->
                    "${contextPart}请将以下口语化、不完整或语序颠倒的表达改写为规范、流畅的书面中文，" +
                    "保持原意，只输出结果：\n$text"
            }
        }
    }

    // ── 请求 / 响应 DTO ────────────────────────────────────────────

    @Serializable
    private data class QwenRequest(
        val model: String,
        val input: QwenInput,
        val parameters: QwenParameters
    )

    @Serializable
    private data class QwenInput(val messages: List<QwenMessage>)

    @Serializable
    private data class QwenMessage(val role: String, val content: String)

    @Serializable
    private data class QwenParameters(
        @SerialName("result_format") val resultFormat: String
    )

    @Serializable
    private data class QwenResponse(val output: QwenOutput)

    @Serializable
    private data class QwenOutput(val choices: List<QwenChoice>)

    @Serializable
    private data class QwenChoice(val message: QwenMessage)

    companion object {
        private const val SYSTEM_PROMPT =
            "你是一个专为听障人士服务的文字优化助手。你的任务是将手语语序或不完整的中文输入转换为自然流畅的中文表达。" +
            "请直接输出优化结果，不要添加解释、前缀或后缀。"
    }
}
