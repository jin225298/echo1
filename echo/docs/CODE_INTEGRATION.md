# 代码集成报告

**日期**: 2026-03-14
**集成范围**: Android 客户端 + BFF 后端
**集成者**: code-integrator

---

## 1. 模块概览

| 模块 | 负责人 | 状态 | 文件路径 |
|------|--------|------|----------|
| Android 客户端 | frontend-developer | ✅ 完成 | `client-android/` |
| BFF 后端 | backend-developer | ✅ 完成 | `server-bff/` |

### 关键文件清单

| 组件 | 客户端文件 | 服务端文件 |
|------|-----------|-----------|
| API 接口定义 | `data/remote/ApiService.kt` | `routes/OptimizeRoute.kt` |
| 数据模型 | `data/remote/ApiModels.kt` | `model/Models.kt` |
| 错误码定义 | `util/ErrorCodes.kt` | 架构文档 §12.2 |
| 输入模式枚举 | `util/InputMode.kt` | `model/Models.kt#OptimizeMode` |
| WebSocket 控制器 | `core/VoiceController.kt` | `routes/AsrRoute.kt` |

---

## 2. 接口一致性检查

### 2.1 语序优化 API (POST /api/v1/optimize)

| 检查项 | 客户端 | 服务端 | 状态 |
|--------|--------|--------|------|
| **请求路径** | `api/v1/optimize` | `/optimize` (挂载于 `/api/v1`) | ✅ 一致 |
| **认证方式** | Bearer JWT (AuthInterceptor) | Bearer JWT (authenticate) | ✅ 一致 |

#### 请求体字段对照

| 字段 | 客户端类型 | 服务端类型 | JSON 序列化名 | 状态 |
|------|-----------|-----------|--------------|------|
| `text` | String | String | `text` | ✅ 一致 |
| `mode` | String | OptimizeMode (enum) | `mode` | ⚠️ 见下文说明 |
| `context` | String? | String? | `context` | ✅ 一致 |

**mode 字段说明**:
- 客户端使用 `String` 类型，通过 `InputMode.apiValue` 获取值
- 服务端使用 `enum class OptimizeMode`，配合 `@SerialName` 注解
- 枚举值映射：
  - `sign_reorder` ↔ `SIGN_REORDER` ✅
  - `normal` ↔ `NORMAL` ✅
- **结论**: JSON 序列化层面一致，无问题

#### 响应体字段对照

| 字段 | 客户端类型 | 服务端类型 | JSON 序列化名 | 状态 |
|------|-----------|-----------|--------------|------|
| `optimized` | String | String | `optimized` | ✅ 一致 |
| `confidence` | Double | Double | `confidence` | ✅ 一致 |
| `processingTimeMs` | Long | Long | `processing_time_ms` | ✅ 一致 |

**结论**: ✅ 语序优化 API 接口完全一致

---

### 2.2 用户注册 API (POST /api/v1/user/register)

| 检查项 | 客户端 | 服务端 | 状态 |
|--------|--------|--------|------|
| **请求路径** | `api/v1/user/register` | `/user/register` (挂载于 `/api/v1`) | ✅ 一致 |
| **认证方式** | 无需认证 | 无需认证 | ✅ 一致 |

#### 请求体字段对照

| 字段 | 客户端类型 | 服务端类型 | JSON 序列化名 | 状态 |
|------|-----------|-----------|--------------|------|
| `deviceId` | String | String | `device_id` | ✅ 一致 |
| `preferences` | Map<String, Any> | UserPreferences? | `preferences` | ❌ **类型不匹配** |

#### 响应体字段对照

| 字段 | 客户端类型 | 服务端类型 | JSON 序列化名 | 状态 |
|------|-----------|-----------|--------------|------|
| `userId` | String | String | `user_id` | ✅ 一致 |
| `jwtToken` | String | String | `jwt_token` | ✅ 一致 |

**发现问题**:

`preferences` 字段类型不一致：
- **客户端**: `Map<String, Any>` - 通用键值对
- **服务端**: `UserPreferences` - 强类型对象
  ```kotlin
  // 服务端定义
  @Serializable
  data class UserPreferences(
      @SerialName("default_mode") val defaultMode: OptimizeMode? = null
  )
  ```

**影响分析**:
- 如果客户端发送 `{"preferences": {"default_mode": "sign_reorder"}}`，服务端可以正确解析
- 如果客户端发送空 Map `{}`，服务端可解析为 `UserPreferences(defaultMode=null)`
- **结论**: 运行时兼容，但类型定义不够严谨

**修复建议**:
```kotlin
// 客户端应改为强类型
data class RegisterRequest(
    @SerializedName("device_id")
    val deviceId: String,
    @SerializedName("preferences")
    val preferences: UserPreferences? = null
)

data class UserPreferences(
    @SerializedName("default_mode")
    val defaultMode: String? = null
)
```

---

### 2.3 语音识别 WebSocket (/api/v1/asr)

| 检查项 | 客户端 | 服务端 | 状态 |
|--------|--------|--------|------|
| **协议** | WebSocket (wss://) | WebSocket (wss://) | ✅ 一致 |
| **路径** | `/api/v1/asr` | `/asr` (挂载于 `/api/v1`) | ✅ 一致 |
| **认证方式** | Bearer JWT (Header) | Bearer JWT (authenticate) | ✅ 一致 |

#### 音频格式

| 参数 | 客户端 | 服务端 (架构定义) | 状态 |
|------|--------|-----------------|------|
| 采样率 | 16kHz | 16kHz | ✅ 一致 |
| 位深 | 16bit | 16bit | ✅ 一致 |
| 声道 | 单声道 | 单声道 | ✅ 一致 |
| 帧大小 | 1280 bytes | 1280 bytes | ✅ 一致 |
| 帧时长 | 40ms | 40ms | ✅ 一致 |

#### 帧格式对照

| 帧类型 | 客户端实现 | 服务端期望 | 状态 |
|--------|-----------|-----------|------|
| 音频数据 | Binary Frame (PCM) | Binary Frame (PCM) | ✅ 一致 |
| 结束信号 | Text Frame: `{"action":"stop"}` | Text Frame: `{"action":"stop"}` | ✅ 一致 |
| 部分结果 | Text Frame: `{"type":"partial","text":"..."}` | Text Frame: `{"type":"partial","text":"..."}` | ✅ 一致 |
| 最终结果 | Text Frame: `{"type":"final","text":"...","confidence":0.88}` | Text Frame: `{"type":"final","text":"...","confidence":0.88}` | ✅ 一致 |

#### WebSocket 关闭码对照

| 关闭码 | 客户端常量 | 服务端定义 | 含义 | 状态 |
|--------|-----------|-----------|------|------|
| 1000 | CLOSE_NORMAL | - | 正常关闭 | ✅ 一致 |
| 4001 | WS_JWT_EXPIRED / ERROR_TOKEN_EXPIRED | JWT Token 过期 | 需刷新 Token | ✅ 一致 |
| 4002 | WS_AUDIO_FORMAT_ERROR / ERROR_AUDIO_FORMAT | 音频格式错误 | - | ✅ 一致 |
| 4003 | WS_SESSION_TIMEOUT / ERROR_SESSION_TIMEOUT | 会话超时 (60s) | 讯飞限制 | ✅ 一致 |
| 4004 | WS_SERVER_ERROR / ERROR_SERVER_INTERNAL | 服务端内部错误 | - | ✅ 一致 |

**结论**: ✅ 语音识别 WebSocket 协议完全一致

---

### 2.4 错误码定义

| 错误码 | 客户端定义 | 服务端定义 (架构 §12.2) | 状态 |
|--------|-----------|----------------------|------|
| OPT_001 | 优化服务超时 | 优化服务超时 | ✅ 一致 |
| OPT_002 | 优化服务内部错误 | 优化服务内部错误 | ✅ 一致 |
| ASR_001 | 语音识别失败 | 语音识别失败 | ✅ 一致 |
| ASR_002 | 语音识别超时 | 语音识别超时 | ✅ 一致 |
| ASR_003 | WebSocket 会话超时 (60s) | WebSocket 会话超时 (60s) | ✅ 一致 |
| AUTH_001 | Token 无效 | Token 无效 | ✅ 一致 |
| AUTH_002 | Token 过期 | Token 过期 | ✅ 一致 |

#### 错误响应格式

| 字段 | 客户端 | 服务端 | 状态 |
|------|--------|--------|------|
| 结构 | `{ "error": { "code": "...", "message": "..." } }` | `{ "error": { "code": "...", "message": "..." } }` | ✅ 一致 |

**结论**: ✅ 错误码定义完全一致

---

## 3. 数据模型对齐

### 3.1 OptimizeRequest

| 字段 | 客户端类型 | 服务端类型 | 可空性 | 默认值 | 状态 |
|------|-----------|-----------|--------|--------|------|
| text | String | String | 非空 | - | ✅ |
| mode | String | OptimizeMode | 非空 | - | ✅ (JSON 兼容) |
| context | String? | String? | 可空 | null | ✅ |

### 3.2 OptimizeResponse

| 字段 | 客户端类型 | 服务端类型 | 可空性 | 状态 |
|------|-----------|-----------|--------|------|
| optimized | String | String | 非空 | ✅ |
| confidence | Double | Double | 非空 | ✅ |
| processingTimeMs | Long | Long | 非空 | ✅ |

### 3.3 RegisterRequest

| 字段 | 客户端类型 | 服务端类型 | 可空性 | 状态 |
|------|-----------|-----------|--------|------|
| deviceId | String | String | 非空 | ✅ |
| preferences | Map<String, Any> | UserPreferences? | 可空 | ❌ 类型不匹配 |

### 3.4 RegisterResponse

| 字段 | 客户端类型 | 服务端类型 | 可空性 | 状态 |
|------|-----------|-----------|--------|------|
| userId | String | String | 非空 | ✅ |
| jwtToken | String | String | 非空 | ✅ |

---

## 4. 发现的不一致问题

### 问题 1: RegisterRequest.preferences 类型不匹配

| 属性 | 值 |
|------|-----|
| **严重级别** | ⚠️ P2 (低优先级) |
| **影响范围** | 用户注册 API |
| **客户端定义** | `Map<String, Any>` |
| **服务端定义** | `UserPreferences?` |
| **运行时影响** | 无（JSON 序列化兼容） |
| **维护风险** | 中（类型不明确，IDE 无法提供代码补全） |

**修复方案**:

客户端应定义强类型 `UserPreferences`：

```kotlin
// 文件: client-android/.../data/remote/ApiModels.kt

data class UserPreferences(
    @SerializedName("default_mode")
    val defaultMode: String? = null
)

data class RegisterRequest(
    @SerializedName("device_id")
    val deviceId: String,
    @SerializedName("preferences")
    val preferences: UserPreferences? = null
)
```

---

## 5. 修复建议

### 5.1 客户端修复 (推荐)

**文件**: `client-android/app/src/main/java/com/signinput/ime/data/remote/ApiModels.kt`

```kotlin
// 新增 UserPreferences 数据类
data class UserPreferences(
    @SerializedName("default_mode")
    val defaultMode: String? = null
)

// 修改 RegisterRequest
data class RegisterRequest(
    @SerializedName("device_id")
    val deviceId: String,
    @SerializedName("preferences")
    val preferences: UserPreferences? = null  // 改为强类型
)
```

### 5.2 服务端修复 (备选)

如果希望保持服务端灵活性，可以修改服务端接收 `Map<String, Any>`：

```kotlin
// 文件: server-bff/.../model/Models.kt

@Serializable
data class UserRegisterRequest(
    @SerialName("device_id") val deviceId: String,
    val preferences: Map<String, JsonElement>? = null  // 使用 JsonElement 保持灵活性
)
```

**推荐方案**: 采用 5.1 客户端修复，保持类型安全。

---

## 6. 集成验证

### 6.1 模块连接测试

| 测试项 | 预期结果 | 验证方法 |
|--------|---------|---------|
| 前端 → 后端 /optimize 调用 | 响应格式正确 | 发送测试请求，验证响应字段 |
| 前端 → 后端 /user/register 调用 | 注册成功，返回 JWT | 首次启动注册流程 |
| WebSocket 连接建立 | 握手成功 | 长按空格触发语音模式 |
| WebSocket 音频帧发送 | 服务端接收正常 | 发送测试音频帧 |
| WebSocket 结果接收 | partial/final 格式正确 | 模拟语音识别流程 |
| 错误响应解析 | 错误码正确映射 | 模拟服务端错误 |

### 6.2 边界条件测试

| 测试场景 | 预期行为 |
|---------|---------|
| JWT Token 过期 (WebSocket 中途) | 收到 4001 关闭码，提示用户重新录音 |
| 音频格式错误 | 收到 4002 关闭码，显示错误提示 |
| 会话超时 60s | 收到 4003 关闭码，自动停止录音 |
| 服务端内部错误 | 收到 4004 关闭码，尝试重连 |
| 空文本优化请求 | 服务端返回参数错误 |
| 超长文本 (>500字符) | 服务端返回参数错误 |

---

## 7. 待处理项

- [x] API 接口路径一致性 ✅
- [x] 请求/响应字段名匹配 ✅
- [x] 数据类型一致性检查 ✅
- [x] 枚举值定义匹配 ✅
- [x] WebSocket 协议一致性 ✅
- [x] 关闭码定义对齐 ✅
- [x] 错误码定义对齐 ✅
- [ ] **修复 RegisterRequest.preferences 类型不匹配** (P2)

---

## 8. 集成结论

| 评估项 | 结果 |
|--------|------|
| **接口一致性** | ✅ 通过 (1 处小问题) |
| **数据模型对齐** | ✅ 通过 (1 处类型建议优化) |
| **WebSocket 协议** | ✅ 完全一致 |
| **错误码定义** | ✅ 完全一致 |
| **阻塞问题** | 无 |

### 最终结论

**✅ 可以进入测试阶段**

客户端与服务端接口定义高度一致，仅发现 1 处低优先级类型定义问题（`RegisterRequest.preferences`），不影响运行时行为，建议在后续迭代中优化为强类型定义。

---

## 附录 A: API 端点汇总

| 端点 | 方法 | 认证 | 客户端调用位置 | 服务端路由 |
|------|------|------|--------------|-----------|
| `/api/v1/optimize` | POST | JWT | `OptimizeApiService.optimize()` | `OptimizeRoute.kt` |
| `/api/v1/user/register` | POST | 无 | `UserApiService.register()` | `UserRoute.kt` |
| `/api/v1/asr` | WebSocket | JWT | `VoiceController.startRecording()` | `AsrRoute.kt` |

---

## 附录 B: 枚举值映射表

### OptimizeMode / InputMode

| API 值 | 客户端枚举 | 服务端枚举 | 显示名称 |
|--------|-----------|-----------|---------|
| `sign_reorder` | `InputMode.SIGN_REORDER` | `OptimizeMode.SIGN_REORDER` | 智能语序 |
| `normal` | `InputMode.NORMAL` | `OptimizeMode.NORMAL` | 标准模式 |

---

**文档版本**: v1.0
**生成时间**: 2026-03-14
**集成者**: code-integrator

---

## 第二轮集成检查

**日期**: 2026-03-14
**检查范围**: 安全修复代码集成验证
**修复清单**: FIX-01 ~ FIX-06

---

### 1. 修复代码集成状态

| 修复项 | 描述 | 客户端 | 服务端 | 集成状态 |
|--------|------|--------|--------|----------|
| **FIX-01** | SQLCipher 密钥直接使用 ByteArray | ✅ 已修复 | N/A | ✅ 通过 |
| **FIX-02** | Release 构建证书指纹强制校验 | ✅ 已修复 | N/A | ✅ 通过 |
| **FIX-03** | 宽松模式激活路径修复 | ✅ 已修复 | N/A | ✅ 通过 |
| **FIX-04** | 离线队列重发机制实现 | ✅ 已修复 | N/A | ✅ 通过 |
| **FIX-05** | JWT Secret 环境变量强制校验 | N/A | ✅ 已修复 | ✅ 通过 |
| **FIX-06** | Token 自动刷新接口 | ❌ **缺失调用** | ✅ 已实现 | ❌ **不完整** |

---

### 2. 新增接口一致性检查

#### 2.1 Token 刷新接口 (POST /api/v1/user/refresh)

| 检查项 | 客户端 | 服务端 | 状态 |
|--------|--------|--------|------|
| **接口路径** | ❌ 未定义 | `/user/refresh` (挂载于 `/api/v1`) | ❌ 缺失 |
| **请求方法** | - | POST | - |
| **认证方式** | - | JWT Bearer (authenticate) | - |
| **请求体** | - | 无（从 JWT 提取 userId） | - |
| **响应模型** | ❌ 未定义 | `TokenRefreshResponse` | ❌ 缺失 |

#### 服务端实现详情

```kotlin
// server-bff/.../routes/UserRoute.kt (L102-127)
authenticate(JWT_AUTH) {
    post("/refresh") {
        val userId = call.getUserId()
        // ... 签发新 Token ...
        call.respond(
            HttpStatusCode.OK,
            TokenRefreshResponse(jwtToken = newToken)
        )
    }
}

// server-bff/.../model/Models.kt (L56-58)
@Serializable
data class TokenRefreshResponse(
    @SerialName("jwt_token") val jwtToken: String
)
```

#### 客户端缺失项

| 缺失项 | 文件位置 | 说明 |
|--------|----------|------|
| `refresh()` 接口方法 | `ApiService.kt` | 未定义 `UserApiService.refresh()` |
| `TokenRefreshResponse` 数据类 | `ApiModels.kt` | 未定义响应模型 |
| Token 刷新逻辑 | `AuthInterceptor.kt` | 仅有 `setToken()/getToken()`，无自动刷新 |
| WebSocket Token 预检刷新 | `VoiceController.kt` | L395-396 有 TODO 注释 |

**VoiceController.kt TODO 注释**:
```kotlin
// L395-396
Timber.w("JWT token expires in ${expiresIn}s (<120s), should refresh before connecting")
// TODO M3：调用 TokenManager.refreshToken() 刷新 Token
```

---

### 3. 修复代码详细验证

#### 3.1 FIX-01: SQLCipher 密钥直接使用 ByteArray ✅

**验证结果**: 通过

```kotlin
// KeystoreManager.kt (L49)
fun getOrCreateDatabasePassphrase(context: Context): ByteArray

// SignInputDatabase.kt (L62-65)
private fun buildDatabase(context: Context, passphrase: ByteArray): SignInputDatabase {
    // ✅ 直接传入 ByteArray，不经过 String 中转
    val factory = SupportFactory(passphrase)
    // ...
}
```

**安全评估**: 密钥不经过 JVM 字符串常量池，避免内存 dump 泄露明文密钥。

---

#### 3.2 FIX-02: Release 构建证书指纹强制校验 ✅

**验证结果**: 通过

```kotlin
// CertificatePinner.kt (L60-71)
val knownPlaceholders = setOf(
    "sha256/AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "sha256/BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB="
)
require(primaryFingerprint !in knownPlaceholders) {
    "CERT_FINGERPRINT_PRIMARY 仍为占位值，Release 构建必须配置真实证书指纹"
}
require(backupFingerprint !in knownPlaceholders) {
    "CERT_FINGERPRINT_BACKUP 仍为占位值，Release 构建必须配置真实证书指纹"
}
```

**安全评估**: Release 构建时若证书指纹为占位值将抛出异常，强制运维配置真实指纹。

---

#### 3.3 FIX-03: 宽松模式激活路径修复 ✅

**验证结果**: 通过

```kotlin
// ApiClient.kt (L121-132)
fun handleCertPinningFailure() {
    val ctx = appContext ?: return
    CertificatePinner.activateRelaxedMode(ctx)  // 激活宽松模式
    synchronized(this) {
        _okHttpClient = null
        _retrofit = null
        _optimizeApi = null
        _userApi = null
    }  // 清空缓存，下次请求重建客户端
}

// OptimizeEngine.kt (L224-235)
catch (e: SSLPeerUnverifiedException) {
    Timber.w(e, "Cert pinning failure detected, activating relaxed mode")
    ApiClient.handleCertPinningFailure()  // 正确调用激活路径
    // ...
}
```

**安全评估**: 证书固定失败后正确激活宽松模式并重建客户端，下次请求将使用系统 CA 验证。

---

#### 3.4 FIX-04: 离线队列重发机制实现 ✅

**验证结果**: 通过

```kotlin
// OfflineQueueWorker.kt
class OfflineQueueWorker(
    private val context: Context,
    private val offlineQueueDao: OfflineQueueDao,
    private val optimizeScope: CoroutineScope
) {
    // 网络恢复监听 (L39-46)
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            optimizeScope.launch { replayOfflineQueue() }
        }
    }

    // 重发逻辑 (L84-129)
    private suspend fun replayOfflineQueue() {
        offlineQueueDao.deleteExpired()  // 清理过期条目
        val pending = offlineQueueDao.getAll()
        for (item in pending) {
            try {
                val response = ApiClient.optimizeApi.optimize(...)
                offlineQueueDao.deleteById(item.id)  // 成功后删除
            } catch (e: UnknownHostException) {
                break  // 网络中断，安全退出
            }
        }
    }
}
```

**安全评估**: 网络恢复时自动重发，网络中断时安全退出，不会崩溃。

---

#### 3.5 FIX-05: JWT Secret 环境变量强制校验 ✅

**验证结果**: 通过

```kotlin
// Application.kt (L93-125)
private fun Application.validateRequiredEnvironmentVariables() {
    val required = listOf(
        "JWT_SECRET", "DB_URL", "DB_USER", "DB_PASSWORD",
        "DATA_HMAC_SECRET", "DATA_AES_KEY"
    )

    val missing = required.filter { (key, _) ->
        System.getenv(key).isNullOrBlank()
    }

    if (missing.isNotEmpty()) {
        throw IllegalStateException("BFF 启动失败：以下必需环境变量未配置：...")
    }

    // JWT Secret 强度校验
    val jwtSecret = System.getenv("JWT_SECRET") ?: ""
    if (jwtSecret.length < 32) {
        throw IllegalStateException(
            "BFF 启动失败：JWT_SECRET 强度不足（当前 ${jwtSecret.length} 字符，要求 ≥ 32）"
        )
    }
}
```

**安全评估**: 启动时强制校验环境变量，JWT Secret 长度不足时拒绝启动。

---

#### 3.6 FIX-06: Token 自动刷新接口 ⚠️ 集成不完整

**验证结果**: 后端已实现，前端缺失调用代码

**后端实现** ✅:
- `POST /api/v1/user/refresh` 端点已实现
- `TokenRefreshResponse` 数据模型已定义
- 需要 JWT 认证，从 Token 中提取 userId

**前端缺失** ❌:
1. `UserApiService` 接口未定义 `refresh()` 方法
2. `ApiModels.kt` 未定义 `TokenRefreshResponse` 数据类
3. `AuthInterceptor` 无自动刷新逻辑
4. `VoiceController` 有 TODO 注释但未实现

---

### 4. 发现的问题

#### 问题 1: Token 刷新接口前端集成缺失

| 属性 | 值 |
|------|-----|
| **严重级别** | ❌ P1 (阻塞) |
| **影响范围** | Token 过期后的用户体验 |
| **问题描述** | 后端已实现 `/api/v1/user/refresh`，但前端缺少调用代码 |
| **影响分析** | JWT Token 过期后用户需重新注册，无法自动续期 |
| **修复方案** | 见下方 |

**前端修复方案**:

```kotlin
// 文件: client-android/.../data/remote/ApiService.kt

interface UserApiService {
    @POST("api/v1/user/register")
    suspend fun register(@Body request: RegisterRequest): RegisterResponse

    // 新增: Token 刷新接口
    @POST("api/v1/user/refresh")
    suspend fun refresh(): TokenRefreshResponse
}
```

```kotlin
// 文件: client-android/.../data/remote/ApiModels.kt

// 新增: Token 刷新响应
data class TokenRefreshResponse(
    @SerializedName("jwt_token")
    val jwtToken: String
)
```

```kotlin
// 文件: client-android/.../data/remote/AuthInterceptor.kt

// 新增: 自动刷新逻辑（伪代码）
suspend fun refreshTokenIfNeeded(): Boolean {
    if (isTokenExpiringSoon()) {
        return try {
            val response = ApiClient.userApi.refresh()
            setToken(response.jwtToken)
            true
        } catch (e: Exception) {
            false
        }
    }
    return true
}
```

---

### 5. 集成验证矩阵

| 测试项 | 预期结果 | 实际结果 | 状态 |
|--------|---------|---------|------|
| SQLCipher 密钥不经过 String | ByteArray 直传 | ✅ 符合预期 | ✅ |
| Release 构建证书指纹校验 | 占位值抛异常 | ✅ 符合预期 | ✅ |
| 证书固定失败激活宽松模式 | 重建客户端 | ✅ 符合预期 | ✅ |
| 网络恢复触发离线队列重发 | 自动重发 | ✅ 符合预期 | ✅ |
| JWT Secret 缺失/过短 | 启动失败 | ✅ 符合预期 | ✅ |
| Token 过期自动刷新 | 调用 /refresh | ❌ 未实现 | ❌ |

---

### 6. 待处理项

- [x] FIX-01: SQLCipher 密钥安全处理 ✅
- [x] FIX-02: 证书指纹强制校验 ✅
- [x] FIX-03: 宽松模式激活路径 ✅
- [x] FIX-04: 离线队列重发机制 ✅
- [x] FIX-05: JWT Secret 强制校验 ✅
- [ ] **FIX-06: 前端 Token 刷新调用代码** ❌ 需补充

---

### 7. 集成结论

| 评估项 | 结果 |
|--------|------|
| **安全修复集成** | ✅ 5/6 项通过 |
| **新增接口一致性** | ❌ 前端缺失 Token 刷新调用 |
| **数据模型对齐** | ❌ 前端缺失 TokenRefreshResponse |
| **阻塞问题** | 1 项 (FIX-06 前端集成不完整) |

### 最终结论

**⚠️ 存在阻塞项，需要处理**

**问题描述**: FIX-06 后端 Token 刷新接口已实现，但前端缺少对应的调用代码，导致 JWT Token 过期后无法自动续期。

**建议处理**:
1. 前端补充 `UserApiService.refresh()` 接口定义
2. 前端补充 `TokenRefreshResponse` 数据模型
3. 前端实现 Token 自动刷新逻辑（AuthInterceptor 或独立 TokenManager）

**优先级**: P1 - 影响用户 Token 过期后的体验

---

**文档版本**: v1.1
**更新时间**: 2026-03-14
**集成者**: code-integrator
