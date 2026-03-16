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

class QwenClient(
    private val httpClient: HttpClient,
    private val apiKey: String,
    private val baseUrl: String = "https://api-inference.modelscope.cn/v1",
    private val model: String = "Qwen/Qwen2.5-72B-Instruct",
    private val timeoutMs: Long = 15000L
) {
    private val logger = LoggerFactory.getLogger(QwenClient::class.java)
    private val json   = Json { ignoreUnknownKeys = true }

    data class OptimizeResult(
        val optimizedText: String,
        val confidence: Double
    )

    data class MultiOptimizeResult(
        val variants: List<OutputVariant>
    )

    data class OutputVariant(
        val label: String,
        val text: String,
        val style: String
    )

    suspend fun optimize(
        text: String,
        mode: OptimizeMode,
        context: String?,
        variant: AbVariant = AbVariant.A
    ): OptimizeResult {
        val prompt = buildPrompt(text, mode, context, variant)

        val requestBody = ChatCompletionRequest(
            model = model,
            messages = listOf(
                ChatMessage(role = "system", content = SYSTEM_PROMPT),
                ChatMessage(role = "user",   content = prompt)
            )
        )

        val response: ChatCompletionResponse = try {
            withTimeout(timeoutMs) {
                httpClient.post("$baseUrl/chat/completions") {
                    contentType(ContentType.Application.Json)
                    header("Authorization", "Bearer $apiKey")
                    setBody(requestBody)
                }.body()
            }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            logger.warn("LLM API timeout after {}ms (variant={})", timeoutMs, variant)
            throw OptimizeTimeoutException()
        } catch (e: Exception) {
            logger.error("LLM API error (variant={}): {}", variant, e.message)
            throw OptimizeServiceException("通义千问服务异常：${e.message}")
        }

        val content = response.choices
            .firstOrNull()
            ?.message
            ?.content
            ?.trim()
            ?: throw OptimizeServiceException("LLM 返回内容为空")

        return OptimizeResult(
            optimizedText = content,
            confidence    = 0.9
        )
    }

    /**
     * 生成多种风格的输出变体，供用户选择
     */
    suspend fun optimizeMulti(
        text: String,
        mode: OptimizeMode,
        context: String?,
        variant: AbVariant = AbVariant.A
    ): MultiOptimizeResult {
        val prompt = buildMultiOutputPrompt(text, mode, context)

        val requestBody = ChatCompletionRequest(
            model = model,
            messages = listOf(
                ChatMessage(role = "system", content = MULTI_OUTPUT_SYSTEM_PROMPT),
                ChatMessage(role = "user",   content = prompt)
            )
        )

        val response: ChatCompletionResponse = try {
            withTimeout(timeoutMs) {
                httpClient.post("$baseUrl/chat/completions") {
                    contentType(ContentType.Application.Json)
                    header("Authorization", "Bearer $apiKey")
                    setBody(requestBody)
                }.body()
            }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            throw OptimizeTimeoutException()
        } catch (e: Exception) {
            logger.error("LLM multi-output error: {}", e.message)
            throw OptimizeServiceException("优化服务异常：${e.message}")
        }

        val content = response.choices
            .firstOrNull()
            ?.message
            ?.content
            ?.trim()
            ?: throw OptimizeServiceException("LLM 返回内容为空")

        return parseMultiOutput(content, text)
    }

    private fun parseMultiOutput(content: String, originalText: String): MultiOptimizeResult {
        val variants = mutableListOf<OutputVariant>()

        val lines = content.lines().filter { it.isNotBlank() }
        for (line in lines) {
            val match = Regex("""^(\d+)[.、．]\s*\[([^\]]+)]\s*(.+)$""").find(line.trim())
            if (match != null) {
                val (_, label, text) = match.destructured
                val style = when {
                    label.contains("标准") || label.contains("书面") -> "formal"
                    label.contains("口语") || label.contains("自然") -> "casual"
                    label.contains("原始") || label.contains("语气") -> "raw"
                    label.contains("简洁") -> "concise"
                    else -> "default"
                }
                variants.add(OutputVariant(label = label, text = text.trim(), style = style))
            }
        }

        if (variants.isEmpty()) {
            variants.add(OutputVariant(label = "标准优化", text = content.trim(), style = "formal"))
            variants.add(OutputVariant(label = "原始输入", text = originalText, style = "raw"))
        }

        return MultiOptimizeResult(variants = variants)
    }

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
                    """${contextPart}请将以下手语语序文本转换为标准中文表达。

规则：
1. 手语语序通常是"主语+宾语+谓语"（如"我 饭 吃"→"我吃饭"），请转为"主语+谓语+宾语"的标准中文语序
2. 手语中常省略助词（的、了、在、把、被）和介词，请适当补充
3. 手语中时间/地点通常前置（如"明天 学校 我 去"→"我明天去学校"），请调整到自然位置
4. 手语中否定词放在动词后（如"我 去 不"→"我不去"），请调整
5. 手语中疑问词放在句尾（如"你 去 哪里"保持不变或调整为"你去哪里？"）
6. 保留原意，不要添加、删除或改变信息内容
7. 只输出转换结果，不解释

输入文本：$text"""
                AbVariant.B ->
                    """${contextPart}以下是手语语序和标准中文对照的示例：

【简单句】
手语：我 医院 去 → 中文：我去医院
手语：他 苹果 吃 → 中文：他在吃苹果
手语：妈妈 菜 做 → 中文：妈妈在做菜

【带时间/地点】
手语：明天 北京 我 去 → 中文：我明天去北京
手语：昨天 图书馆 他 书 看 → 中文：他昨天在图书馆看书
手语：下午 公园 我们 走 → 中文：我们下午去公园

【带程度/状态】
手语：饭 我 想 吃 → 中文：我想吃饭
手语：水 他 要 喝 → 中文：他要喝水
手语：作业 我 完成 已经 → 中文：我已经完成作业了

【否定句】
手语：我 去 不 → 中文：我不去
手语：他 知道 不 → 中文：他不知道
手语：钱 够 不 → 中文：钱不够

【复杂句】
手语：我 朋友 一起 电影 看 想 → 中文：我想和朋友一起看电影
手语：老师 说 考试 下周 → 中文：老师说下周考试
手语：天气 好 今天 出去 我们 玩 → 中文：今天天气好，我们出去玩
手语：妈妈 我 衣服 买 新 → 中文：妈妈给我买了新衣服
手语：他 我 告诉 事情 一个 → 中文：他告诉了我一件事情

请将以下手语语序转换为标准中文，只输出结果：
$text"""
            }
            OptimizeMode.NORMAL -> when (variant) {
                AbVariant.A ->
                    "${contextPart}请将以下语音识别文本整理为通顺流畅的中文。去除多余的语气词（嗯、啊、那个），修正口误和重复，保持原意。只输出结果：\n$text"
                AbVariant.B ->
                    """${contextPart}请将以下口语化、不完整或有语序问题的文本改写为规范、流畅的书面中文。

规则：
1. 去除语气词和填充词（嗯、啊、那个、就是说）
2. 修正口误、重复和漏字
3. 调整为自然的书面语序
4. 保持原意不变
5. 只输出结果

输入文本：$text"""
            }
        }
    }

    private fun buildMultiOutputPrompt(
        text: String,
        mode: OptimizeMode,
        context: String?
    ): String {
        val contextPart = if (!context.isNullOrBlank()) "对话上下文：$context\n" else ""
        return when (mode) {
            OptimizeMode.SIGN_REORDER ->
                """${contextPart}请将以下手语语序文本转换为多种风格的中文表达。每种风格单独一行，格式：序号. [风格标签] 文本内容

要求的风格：
1. [标准书面] 规范的书面中文语序
2. [自然口语] 日常口语化的表达
3. [简洁表达] 最简短的表达方式

手语输入：$text"""
            OptimizeMode.NORMAL ->
                """${contextPart}请将以下语音识别文本整理为多种风格。每种风格单独一行，格式：序号. [风格标签] 文本内容

要求的风格：
1. [标准书面] 去除语气词，规范书面表达
2. [自然口语] 保留部分语气词的自然表达
3. [原始整理] 仅修正明显错误，尽量保留原始表达

语音识别文本：$text"""
        }
    }

    @Serializable
    private data class ChatCompletionRequest(
        val model: String,
        val messages: List<ChatMessage>,
        @SerialName("enable_thinking") val enableThinking: Boolean = false
    )

    @Serializable
    private data class ChatMessage(val role: String, val content: String)

    @Serializable
    private data class ChatCompletionResponse(val choices: List<ChatChoice>)

    @Serializable
    private data class ChatChoice(val message: ChatMessage)

    companion object {
        private const val SYSTEM_PROMPT =
            "你是一个专为听障人士服务的文字优化助手。你的核心任务是将手语语序（SOV）转换为标准中文语序（SVO）。" +
            "手语语序的特点：主语+宾语+谓语、时间地点前置、省略助词和介词、否定词后置。" +
            "你需要准确理解手语语序规律并转换为自然的中文，不添加原文没有的信息。" +
            "直接输出优化结果，不要添加任何解释、前缀或后缀。"

        private const val MULTI_OUTPUT_SYSTEM_PROMPT =
            "你是一个文字优化助手，擅长将文本转换为多种风格。" +
            "请严格按照要求的格式输出，每种风格一行，格式为：序号. [风格标签] 文本内容。" +
            "不要添加其他解释。"
    }
}
