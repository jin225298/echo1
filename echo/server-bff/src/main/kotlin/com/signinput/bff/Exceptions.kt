package com.signinput.bff

import io.ktor.http.*

/**
 * BFF 业务异常基类
 *
 * @param errorCode  统一错误码（格式：DOMAIN_CODE，见架构 §12.2）
 * @param message    用户可见的错误描述
 * @param httpStatus HTTP 状态码
 */
open class BffException(
    val errorCode: String,
    override val message: String,
    val httpStatus: HttpStatusCode = HttpStatusCode.BadRequest
) : RuntimeException(message)

// ── 优化服务错误码（OPT_xxx）────────────────────────────────────────

class OptimizeTimeoutException : BffException(
    errorCode = "OPT_001",
    message = "优化服务超时，请稍后重试",
    httpStatus = HttpStatusCode.GatewayTimeout
)

class OptimizeServiceException(msg: String = "优化服务内部错误") : BffException(
    errorCode = "OPT_002",
    message = msg,
    httpStatus = HttpStatusCode.InternalServerError
)

// ── 语音识别错误码（ASR_xxx）────────────────────────────────────────

class AsrFailedException(msg: String = "语音识别失败") : BffException(
    errorCode = "ASR_001",
    message = msg,
    httpStatus = HttpStatusCode.InternalServerError
)

class AsrTimeoutException : BffException(
    errorCode = "ASR_002",
    message = "语音识别超时，请稍后重试",
    httpStatus = HttpStatusCode.GatewayTimeout
)

class AsrSessionTimeoutException : BffException(
    errorCode = "ASR_003",
    message = "语音会话超时（最长 60 秒），请重新录音",
    httpStatus = HttpStatusCode.RequestTimeout
)

// ── 认证错误码（AUTH_xxx）────────────────────────────────────────────

class InvalidTokenException : BffException(
    errorCode = "AUTH_001",
    message = "Token 无效，请重新登录",
    httpStatus = HttpStatusCode.Unauthorized
)

class TokenExpiredException : BffException(
    errorCode = "AUTH_002",
    message = "Token 已过期，请重新登录",
    httpStatus = HttpStatusCode.Unauthorized
)

// ── 参数校验错误码（PARAM_xxx）───────────────────────────────────────

class InvalidParamException(msg: String) : BffException(
    errorCode = "PARAM_001",
    message = msg,
    httpStatus = HttpStatusCode.BadRequest
)
