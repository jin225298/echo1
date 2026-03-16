package com.signinput.bff.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// ── 统一错误响应 ────────────────────────────────────────────────────

@Serializable
data class ErrorResponse(val error: ErrorDetail)

@Serializable
data class ErrorDetail(val code: String, val message: String)

// ── 语序优化 API 请求 / 响应（§6.1）────────────────────────────────

/**
 * 优化请求上下文
 * 
 * v1.3 修复：与 Android 客户端 OptimizeContext 对齐
 * - appPackage: 当前应用包名，用于上下文感知优化
 * 
 * 注意：字段名使用 camelCase 以匹配客户端 JSON 序列化
 */
@Serializable
data class OptimizeContext(
    val appPackage: String? = null  // 使用 camelCase 匹配客户端
)

@Serializable
data class OptimizeRequest(
    val text: String,
    val mode: OptimizeMode,
    val context: OptimizeContext? = null  // 修复：改为对象类型
)

@Serializable
enum class OptimizeMode {
    @SerialName("sign_reorder") SIGN_REORDER,
    @SerialName("normal")       NORMAL
}

@Serializable
data class OptimizeResponse(
    val optimized: String,
    val confidence: Double,
    @SerialName("processing_time_ms") val processingTimeMs: Long
)

@Serializable
data class MultiOptimizeRequest(
    val text: String,
    val mode: OptimizeMode,
    val context: OptimizeContext? = null
)

@Serializable
data class MultiOptimizeResponse(
    val variants: List<OutputVariantDto>,
    @SerialName("processing_time_ms") val processingTimeMs: Long
)

@Serializable
data class OutputVariantDto(
    val label: String,
    val text: String,
    val style: String
)

// ── 用户管理 API 请求 / 响应（§6.3）────────────────────────────────

@Serializable
data class UserRegisterRequest(
    @SerialName("device_id") val deviceId: String,
    val preferences: UserPreferences? = null
)

@Serializable
data class UserPreferences(
    @SerialName("default_mode") val defaultMode: OptimizeMode? = null
)

@Serializable
data class UserRegisterResponse(
    @SerialName("user_id")   val userId: String,
    @SerialName("jwt_token") val jwtToken: String
)

@Serializable
data class TokenRefreshResponse(
    @SerialName("jwt_token") val jwtToken: String
)

// ── ASR WebSocket 帧（§6.2）────────────────────────────────────────

@Serializable
data class AsrStopFrame(val action: String = "stop")

@Serializable
data class AsrStartFrame(val action: String = "start")

/**
 * ASR 连接确认消息
 * 
 * v1.3 新增：WebSocket 连接成功后发送给客户端
 */
@Serializable
data class AsrConnectedMessage(val type: String = "connected")

@Serializable
data class AsrPartialResult(
    val type: String = "partial",
    val text: String
)

@Serializable
data class AsrFinalResult(
    val type: String = "final",
    val text: String,
    val confidence: Double
)

@Serializable
data class AsrErrorMessage(
    val type: String = "error",
    val message: String,
    val code: Int
)

// ── A/B 测试变体（§2.1 / §11.3）────────────────────────────────────

/**
 * A/B 测试变体
 *
 * 用于快速验证不同 Prompt 策略（见架构 §2.1 "A/B 测试框架内置"）：
 * - [A]：标准 Prompt（控制组）
 * - [B]：few-shot 增强 Prompt（实验组）
 *
 * 分配规则：基于 pseudoUserId 哈希值取模，相同用户始终分配同一变体。
 * 统计规则：仅记录聚合命中次数，不关联具体用户（§11.3 A/B 测试隔离）。
 */
enum class AbVariant { A, B }

// ── 服务端数据模型（§4.1.1）────────────────────────────────────────

/**
 * 优化记录（字段级加密 + 伪匿名化）
 *
 * - [pseudoUserId]              HMAC-SHA256(userId, server_secret)，非明文 userId
 * - [encryptedOriginalText]     AES-256-GCM 加密后的 Base64 字符串
 * - [encryptedOptimizedText]    AES-256-GCM 加密后的 Base64 字符串
 * - mode 字段已删除（见架构 §4.1.1 第三层）
 */
data class OptimizeRecord(
    val id: String,
    val pseudoUserId: String,
    val encryptedOriginalText: String,
    val encryptedOptimizedText: String,
    val processingTimeMs: Long,
    val timestamp: Long,
    val expiresAt: Long
)

/**
 * 审计日志（IP 脱敏，见 §4.1.1）
 */
data class AuditLog(
    val id: String,
    val pseudoUserId: String,
    val action: String,
    val maskedIp: String,    // 仅保留前两段，如 "192.168.*.*"
    val timestamp: Long,
    val details: Map<String, String>  // 不含用户输入内容
)

/**
 * 每日聚合统计（替代 mode 字段的分析需求，见 §4.1.1）
 */
data class DailyUsageStats(
    val date: String,
    val totalOptimizeCount: Int,
    val signReorderCount: Int,
    val normalCount: Int,
    val avgProcessingTimeMs: Long
)
