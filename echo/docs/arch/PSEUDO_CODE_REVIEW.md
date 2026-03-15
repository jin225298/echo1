# 伪代码预演报告

**角色**：高级程序员  
**日期**：2026-03-14  
**对象**：Evolved_ARCH.md v1.1

---

## 1. 核心模块伪代码

### 1.1 客户端核心模块

#### 1.1.1 GapBuffer 文本缓冲区

```kotlin
// GapBuffer - 光标感知的文本缓冲区
class GapBuffer(initialCapacity: Int = 512) {
    private var buf = CharArray(initialCapacity)
    private var gapStart = 0
    private var gapEnd = initialCapacity
    var cursor: Int = 0
        private set
    
    fun insert(c: Char) = insertAt(cursor, c.toString())
    fun delete() = deleteAt(cursor - 1)
    fun moveCursor(pos: Int) { /* 移动gap位置 */ }
    fun getText(): CharSequence = /* 合并gap前后文本 */
    fun getComposingRegion(): IntRange = /* 返回composing范围 */
    
    // 与 InputConnection 同步
    fun syncFromInputConnection(textBefore: CharSequence, cursorPos: Int) {
        // 同步外部文本状态到 GapBuffer
    }
}

// 使用场景
class InputController {
    private val textBuffer = GapBuffer()
    
    fun onKeyDown(key: Char) {
        textBuffer.insert(key)
        updateComposingText(textBuffer.getText())
    }
    
    fun onDelete() {
        textBuffer.delete()
        updateComposingText(textBuffer.getText())
    }
    
    fun onCursorMove(newPos: Int) {
        textBuffer.moveCursor(newPos)
    }
}
```

#### 1.1.2 OptimizeFlow 优化流程

```kotlin
// 优化引擎
class OptimizeEngine(
    private val cache: CacheManager,
    private val api: OptimizeApi,
    private val rules: RuleEngine
) {
    private val textVersion = AtomicInteger(0)
    
    // 优化入口
    suspend fun optimize(text: String): OptimizeResult {
        val snapshotText = text
        val snapshotVersion = textVersion.get()
        
        // 1. L1 缓存查找
        cache.get(text)?.let { return it }
        
        // 2. L2/L3 缓存查找
        cache.fuzzyGet(text)?.let { return it }
        
        // 3. 调用 API
        return try {
            val result = api.optimize(snapshotText)
            
            // 4. 写入缓存
            cache.put(snapshotText, result)
            
            result
        } catch (e: TimeoutException) {
            // 4. 降级到规则引擎
            rules.optimize(snapshotText)
        }
    }
    
    // 过期检测
    fun onTextChanged() = textVersion.incrementAndGet()
}

// 优化结果
sealed class OptimizeResult {
    data class Success(
        val original: String,
        val optimized: String,
        val confidence: Float,
        val processingTimeMs: Long
    ) : OptimizeResult()
    
    data class Fallback(
        val original: String,
        val optimized: String,
        val note: String = "降级模式"
    ) : OptimizeResult()
    
    data class Error(val message: String) : OptimizeResult()
}
```

#### 1.1.3 VoiceController 语音控制

```kotlin
// 语音控制器
class VoiceController(
    private val audioRecorder: AudioRecorder,
    private val wsClient: WebSocketClient
) {
    private var isRecording = false
    private var partialResult = ""
    
    // 开始录音
    suspend fun startRecording() {
        if (!hasRecordPermission()) {
            requestPermission()
            return
        }
        
        isRecording = true
        audioRecorder.start()
        
        // 启动 WebSocket 连接
        wsClient.connect()
        
        // 边录边传
        audioRecorder.onAudioData = { data ->
            wsClient.send(data)
        }
    }
    
    // 停止录音
    suspend fun stopRecording(): String {
        isRecording = false
        audioRecorder.stop()
        
        // 等待最终识别结果（带超时）
        return withTimeout(3000) {
            wsClient.awaitFinalResult()
        }
    }
    
    // 取消录音
    fun cancel() {
        isRecording = false
        audioRecorder.stop()
        wsClient.disconnect()
    }
}

// 权限处理
class PermissionManager {
    fun requestRecordPermission(activity: Activity) {
        // 透明 Activity 方案
    }
    
    fun hasRecordPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            appContext, 
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }
}
```

### 1.2 BFF 后端核心模块

#### 1.2.1 Ktor API 路由

```kotlin
// 主应用
fun Application.module() {
    // JWT 认证
    install(Authentication) {
        jwt {
            verifier(JWT_VERIFIER)
            validate { credential ->
                UserIdPrincipal(credential.payload.subject)
            }
        }
    }
    
    // 路由
    routing {
        // 语序优化
        post("/api/v1/optimize") {
            val request = call.receive<OptimizeRequest>()
            val userId = call.principal<UserIdPrincipal>()?.name
            
            val result = optimizeService.optimize(
                text = request.text,
                mode = request.mode,
                userId = userId
            )
            
            call.respond(result.toResponse())
        }
        
        // 语音识别（WebSocket）
        webSocket("/api/v1/asr") {
            val userId = call.principal<UserIdPrincipal>()?.name
            asrService.handleSession(this, userId)
        }
        
        // 用户注册
        post("/api/v1/user/register") {
            val request = call.receive<RegisterRequest>()
            val result = userService.register(request)
            call.respond(result)
        }
    }
}
```

#### 1.2.2 AI Router

```kotlin
// AI 路由
class AIRouter(
    private val qwenClient: QwenClient,
    private val iflytekClient: IflytekClient,
    private val ruleEngine: RuleEngine
) {
    suspend fun optimize(text: String, mode: String): OptimizeResponse {
        return when (mode) {
            "sign_reorder" -> {
                // 主路径：通义千问
                try {
                    qwenClient.generate(
                        prompt = buildPrompt(text),
                        temperature = 0.7
                    )
                } catch (e: Exception) {
                    // 降级到规则引擎
                    ruleEngine.optimize(text)
                }
            }
            else -> ruleEngine.optimize(text)
        }
    }
    
    suspend fun asr(audioStream: Flow<ByteBuffer>): ASRResponse {
        // 讯飞 WebSocket 流式识别
        return iflytekClient.recognize(audioStream)
    }
    
    private fun buildPrompt(text: String): String {
        return """
            你是一个专门帮助听障用户优化文字表达的助手。
            用户输入的是手语语序，需要转换为标准中文语序。
            
            用户输入：$text
            
            请直接输出优化后的文本，不要添加解释。
        """.trimIndent()
    }
}
```

### 1.3 数据模型

#### 1.3.1 客户端数据模型

```kotlin
// 优化请求/响应
data class OptimizeRequest(
    val text: String,
    val mode: String = "sign_reorder",
    val context: String? = null
)

data class OptimizeResponse(
    val optimized: String,
    val confidence: Float,
    val processingTimeMs: Long
)

// 离线队列记录
@Entity(tableName = "offline_queue")
data class OfflineQueueEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val mode: String,
    val timestamp: Long,
    val status: String // PENDING, COMPLETED, FAILED, CANCELLED
)

// 缓存记录
@Entity(tableName = "cache")
data class CacheEntity(
    @PrimaryKey val textHash: String,
    val originalText: String,
    val optimizedText: String,
    val confidence: Float,
    val timestamp: Long
)
```

#### 1.3.2 服务端数据模型

```kotlin
// 用户表
data class User(
    val id: String,
    val deviceId: String,
    val createdAt: Long,
    val preferences: Json
)

// 优化记录
data class OptimizeRecord(
    val id: String,
    val userId: String,
    val originalText: String,
    val optimizedText: String,
    val mode: String,
    val processingTimeMs: Long,
    val timestamp: Long
)

// 审计日志
data class AuditLog(
    val id: String,
    val userId: String,
    val action: String,
    val requestIp: String,
    val timestamp: Long,
    val details: Json
)
```

---

## 2. 模块交互验证

### 2.1 客户端模块交互

```
用户输入
    ↓
InputController.onKeyDown()
    ↓
GapBuffer.insert() → textBuffer.getText()
    ↓
InputConnection.setComposingText()  [显示组合状态]
    ↓
用户点击"优化"按钮
    ↓
OptimizeEngine.optimize(textBuffer.getText())
    ├─ → CacheManager.get() [L1/L2/L3]
    ├─ → OptimizeApi.post() [网络请求]
    └─ → RuleEngine.optimize() [降级兜底]
    ↓
OptimizeResult
    ├─ Success → 预览栏显示 + 用户确认
    │   └─ InputConnection.commitText()
    │
    ├─ Fallback → 预览栏显示(标注"降级模式")
    │   └─ 用户确认或取消
    │
    └─ Error → 显示错误提示
```

**验证结果**：模块交互流程清晰，数据流单向无环。

### 2.2 客户端-服务端交互

```
客户端                                    服务端
  │                                        │
  ├─ POST /api/v1/optimize ──────────────→│
  │  {text, mode} + JWT                   │
  │                                        ├─→ JWT验证
  │                                        ├─→ AI Router
  │                                        │   ├─→ Qwen API
  │                                        │   ├─→ 规则引擎[降级]
  │                                        │   └─→ Redis缓存
  │                                        │
  │←──────────────────────────────────────┤
  │  {optimized, confidence, time}         │
  │                                        │
  ├─ WebSocket /api/v1/asr ──────────────→│
  │  [音频流]                               │
  │                                        ├─→ 讯飞 WebSocket
  │                                        │
  │←──────────────────────────────────────┤
  │  {partial, final, confidence}         │
```

**验证结果**：API 接口定义与模块实现匹配。

### 2.3 异常处理链

```
异常场景                        处理策略
─────────────────────────────────────────────
网络超时(5s)                   → 规则引擎降级
LLM API 错误                   → 规则引擎降级 + 日志记录
WebSocket 连接断开             → 自动重连(3次) + 提示用户
缓存写入失败                   → 降级到内存 + 重试
JWT Token 过期                 → 返回 401，客户端刷新 Token
```

**验证结果**：异常处理覆盖主要失败场景。

---

## 3. 发现的问题

### 3.1 潜在逻辑冲突

| 问题 | 严重程度 | 说明 | 建议 |
|------|---------|------|------|
| **GapBuffer 与 InputConnection 同步** | 高 | GapBuffer 需要从 InputConnection 同步外部文本状态，但 `getTextBeforeCursor()` 可能返回 null。需要处理边界情况 | 增加 null 检查和默认值 |
| **离线队列并发写入** | 中 | 用户快速连续点击"优化"时，可能产生并发写入 SQLCipher。需要加锁或使用协程同步机制 | 使用 Room withTransaction |
| **WebSocket 音频流结束检测** | 中 | 讯飞 WebSocket 的流结束信号需要明确处理，避免客户端等待超时 | 增加明确的流结束标记 |
| **JWT Token 刷新时机** | 中 | Token 过期时客户端可能正在等待优化结果，需要设计刷新机制 | 增加 Token 刷新拦截器 |

### 3.2 接口不一致风险

| 问题 | 说明 | 建议 |
|------|------|------|
| **optimize API 的 mode 字段** | 客户端使用 "sign_reorder"，需要确认服务端理解一致 | 在共享的 API Contract 文档中明确定义 |
| **confidence 字段类型** | 客户端和服务端都使用 Float，需要确认精度一致 | 统一使用 Decimal(3,2) |

### 3.3 性能瓶颈识别

| 潜在瓶颈 | 场景 | 建议 |
|-----------|------|------|
| **SQLCipher 批量写入** | 2秒周期的批量写入在高并发下可能阻塞 | 考虑使用协程 IO 线程池 |
| **LLM API 并发限制** | 峰值 QPS > 20 时会被限流 | 实现请求队列 + 速率限制 |
| **WebSocket 长连接** | 用户切换输入法时连接需要管理 | 实现连接生命周期管理 |

---

## 4. 预演结论

### 4.1 整体评估

| 维度 | 评估 |
|------|------|
| **架构完整性** | ✅ 核心模块齐全，接口定义清晰 |
| **模块交互** | ✅ 数据流单向，无明显环依赖 |
| **异常处理** | ✅ 覆盖主要失败场景 |
| **安全设计** | ✅ JWT 认证、证书固定、数据加密 |

### 4.2 通过条件

- [x] 核心模块伪代码可实现
- [x] 模块间接口匹配
- [x] 数据流清晰可追踪
- [x] 异常处理机制健全

### 4.3 需关注问题

| 问题 | 优先级 | 状态 |
|------|--------|------|
| GapBuffer 与 InputConnection 同步边界处理 | P0 | 需实现时注意 |
| 离线队列并发写入控制 | P1 | 需实现时注意 |
| JWT Token 刷新机制 | P1 | 需实现时注意 |
| LLM API 并发限流 | P1 | 需实现时注意 |

---

## 5. 预演结论

**结论**：✅ 架构可行，可以开始开发

**理由**：
1. 核心模块伪代码逻辑清晰，可实现性高
2. 模块间接口定义一致，无明显冲突
3. 异常处理机制覆盖主要场景
4. 识别的潜在问题均在可控范围内

**后续行动**：
1. 进入任务拆解阶段
2. 分发给子程序员开始实现
3. 实现时重点关注 P0 优先级问题

---

*本报告由高级程序员出具，验证架构的工程可行性。*

*"伪代码不只是写给自己看的，更是发现问题的第一步。"*

---

**文档版本**：pseudo_code_review.md v1.0  
**下一步**：进入用户确认环节
