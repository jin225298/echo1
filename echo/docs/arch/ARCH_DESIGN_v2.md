# 架构设计 v2 - 安全稳健方案

**架构师**：B（安全与稳健派）  
**文档版本**：v2.0  
**日期**：2026-03-14  
**状态**：方案提案

> **设计信条**：墨菲定律永远生效。任何可能出错的地方都会出错——尤其在网络不稳定的移动端、涉及残障人群敏感数据的场景下，稳健性不是可选项，而是生命线。

---

## 1. 核心设计理念

### 1.1 五大原则

| # | 原则 | 含义 |
|---|------|------|
| 1 | **安全第一** | 听障人群的输入数据属于健康相关敏感信息，任何泄露都可能导致歧视性后果。安全不可妥协。 |
| 2 | **离线可用** | 云端处理是主路径，但离线状态下键盘的基础输入能力 **必须** 可用，AI 增强优雅降级。 |
| 3 | **失败透明** | 任何 AI 处理失败，用户的原始输入 **绝不丢失**，且用户可清晰感知当前状态。 |
| 4 | **最小权限** | 只申请必要的 Android 权限，只采集必要的数据，只在用户明确授权后上传。 |
| 5 | **可审计** | 所有涉及用户数据的操作可追溯，为合规审计提供完整证据链。 |

### 1.2 设计哲学

```
可靠性 > 性能 > 开发速度

宁可响应慢 200ms，也不能丢失用户输入。
宁可多写 30% 的防御性代码，也不能让异常传播到用户界面。
宁可功能少而稳，也不能功能多而崩。
```

---

## 2. 系统架构图

```
                        ┌─────────────────────────────────────────────────┐
                        │              Cloud (Alibaba Cloud / Tencent)     │
                        │                                                  │
                        │  ┌──────────┐  ┌──────────┐  ┌──────────────┐  │
                        │  │ API GW   │  │ AI Service│  │ User Service │  │
                        │  │ (Kong/   │→ │ ┌──────┐  │  │ ┌──────────┐│  │
                        │  │  Nginx)  │  │ │语序重构│ │  │ │授权管理  ││  │
                        │  │ ┌──────┐ │  │ │模型   │ │  │ │用户画像  ││  │
                        │  │ │限流  │ │  │ └──────┘  │  │ │习惯学习  ││  │
                        │  │ │认证  │ │  │ ┌──────┐  │  │ └──────────┘│  │
                        │  │ │审计  │ │  │ │语音识别│ │  │             │  │
                        │  │ └──────┘ │  │ │模型   │ │  └──────────────┘  │
                        │  └──────────┘  │ └──────┘  │                    │
                        │       ↑        │ ┌──────┐  │  ┌──────────────┐  │
                        │       │        │ │熔断器 │ │  │ Audit Log    │  │
                        │       │        │ │降级   │ │  │ (不可篡改)    │  │
                        │       │        │ └──────┘  │  └──────────────┘  │
                        │       │        └──────────┘                     │
                        └───────┼──────────────────────────────────────────┘
                                │ HTTPS/TLS 1.3 + Certificate Pinning
                                │ (⚠ 容错点: 网络中断 → 降级到离线模式)
                                │
┌───────────────────────────────┼───────────────────────────────────────────┐
│  Android Device               │                                           │
│                               │                                           │
│  ┌────────────────────────────┴─────────────────────────────────────┐    │
│  │                     Sign-Input IME Service                       │    │
│  │                                                                   │    │
│  │  ┌─────────────┐  ┌─────────────┐  ┌──────────────────────────┐ │    │
│  │  │ Keyboard UI │  │ Preview Bar │  │   Network Layer          │ │    │
│  │  │ ┌─────────┐ │  │ ┌─────────┐ │  │ ┌──────────────────────┐│ │    │
│  │  │ │26键布局 │ │  │ │原文展示 │ │  │ │ OkHttp + Retrofit    ││ │    │
│  │  │ │长按检测 │ │  │ │优化展示 │ │  │ │ + 证书固定           ││ │    │
│  │  │ │触觉反馈 │ │  │ │对比视图 │ │  │ │ + 自动重试           ││ │    │
│  │  │ └─────────┘ │  │ └─────────┘ │  │ │ + 超时控制           ││ │    │
│  │  └─────────────┘  └─────────────┘  │ └──────────────────────┘│ │    │
│  │         │                │          └──────────────────────────┘ │    │
│  │         ↓                ↓                     ↑                 │    │
│  │  ┌───────────────────────────────────────────────────────────┐   │    │
│  │  │              Core Engine (核心引擎)                        │   │    │
│  │  │  ┌──────────┐ ┌──────────┐ ┌──────────┐ ┌─────────────┐ │   │    │
│  │  │  │输入状态机│ │文本缓冲区│ │模式管理器│ │离线缓存队列 │ │   │    │
│  │  │  │(FSM)     │ │(安全)    │ │          │ │(Room DB)    │ │   │    │
│  │  │  └──────────┘ └──────────┘ └──────────┘ └─────────────┘ │   │    │
│  │  └───────────────────────────────────────────────────────────┘   │    │
│  │                              │                                   │    │
│  │  ┌───────────────────────────┴───────────────────────────────┐   │    │
│  │  │              Security Layer (安全层)                       │   │    │
│  │  │  ┌──────────┐ ┌──────────┐ ┌──────────┐ ┌─────────────┐ │   │    │
│  │  │  │数据加密  │ │权限守卫  │ │安全存储  │ │输入日志脱敏 │ │   │    │
│  │  │  │(AES-256) │ │          │ │(Keystore)│ │             │ │   │    │
│  │  │  └──────────┘ └──────────┘ └──────────┘ └─────────────┘ │   │    │
│  │  └───────────────────────────────────────────────────────────┘   │    │
│  └───────────────────────────────────────────────────────────────────┘    │
│                                                                           │
│  ┌───────────────────────────────────────────────────────────────────┐    │
│  │  Local Storage (本地存储)                                         │    │
│  │  ┌───────────┐  ┌───────────────┐  ┌──────────────────────────┐  │    │
│  │  │ Room DB   │  │ EncryptedSP   │  │ AndroidKeystore          │  │    │
│  │  │ (离线队列 │  │ (用户偏好设置 │  │ (密钥安全存储)            │  │    │
│  │  │  习惯数据)│  │  授权状态)    │  │                          │  │    │
│  │  └───────────┘  └───────────────┘  └──────────────────────────┘  │    │
│  └───────────────────────────────────────────────────────────────────┘    │
└───────────────────────────────────────────────────────────────────────────┘

图例: → 数据流向    ⚠ 容错点标注
```

---

## 3. 关键技术选型

| 组件 | 选型 | 理由（安全/稳健角度） |
|------|------|----------------------|
| **客户端语言** | Kotlin (100%) | 空安全特性从语言层面消除 NPE；协程提供结构化并发，避免回调地狱导致的状态泄露 |
| **最低 API 版本** | Android API 26 (8.0) | 覆盖 95%+ 设备；API 26 起支持 `Autofill` 框架和更完善的 `Keystore` API |
| **IME 框架** | Android InputMethodService | 原生 IME 框架，避免第三方包装层引入的不可控风险 |
| **UI 框架** | Jetpack Compose | 声明式 UI 状态管理更可预测，减少 UI 状态不一致 Bug |
| **本地数据库** | Room (SQLCipher加密) | 编译期 SQL 检查 + 数据库级加密，防止 root 设备数据泄露 |
| **偏好存储** | EncryptedSharedPreferences | Jetpack Security 库，自动处理密钥管理 |
| **网络层** | OkHttp 4 + Retrofit 2 | 成熟稳定；原生支持证书固定(Certificate Pinning)、连接池管理、请求重试 |
| **依赖注入** | Hilt (Dagger) | 编译期依赖检查，运行时零反射开销，减少崩溃隐患 |
| **后端框架** | Spring Boot 3 (Kotlin) | 成熟的安全生态(Spring Security)；完善的可观测性(Micrometer + Actuator) |
| **API 网关** | Kong / Nginx | 统一限流、认证、审计；避免单个服务暴露 |
| **AI - 语序重构** | 通义千问 Qwen-2.5 API（主）+ 本地轻量模型（降级备选） | 国内大模型合规优势；备用模型保障离线可用 |
| **AI - 语音识别** | Paraformer (FunASR) 自部署 | 可微调适配听障发音特征；数据不出境；自部署可控 |
| **日志/监控** | SLF4J + ELK + Prometheus + Grafana | 完整的可观测性链路，问题可追溯 |

### 3.1 技术选型的安全考量说明

**为什么不用 Flutter/React Native？**
- 输入法是系统级服务，与 Android IME 框架深度绑定
- 跨平台框架在 `InputConnection`、`EditorInfo` 等底层 API 交互上存在不可控的兼容性风险
- 原生开发可直接使用 Android Keystore、BiometricPrompt 等安全 API
- MVP 仅 Android，无跨平台需求

**为什么语音识别自部署而非调第三方 API？**
- 听障人士的语音样本属于高度敏感的健康相关数据
- 第三方 ASR 服务的数据处理条款通常不满足残障人群数据的合规要求
- 自部署可完全控制数据生命周期，满足《个人信息保护法》的"单独同意"要求
- Paraformer 支持微调，可显著提升听障语音识别率

---

## 4. 模块划分

### 4.1 客户端模块结构

```
com.signinput.ime/
├── app/                          # Application 入口
│   ├── SignInputApplication.kt   # Hilt Application
│   └── CrashHandler.kt          # 全局未捕获异常处理器
│
├── ime/                          # IME 核心模块
│   ├── SignInputService.kt       # InputMethodService 实现
│   ├── InputStateMachine.kt      # 输入状态机 (FSM)
│   └── TextBufferManager.kt     # 安全文本缓冲区管理
│
├── ui/                           # UI 层 (Compose)
│   ├── keyboard/
│   │   ├── KeyboardLayout.kt     # 26 键布局
│   │   ├── KeyTouchHandler.kt    # 触摸事件处理
│   │   └── LongPressDetector.kt  # 长按空格检测
│   ├── preview/
│   │   ├── PreviewBar.kt         # 优化预览栏
│   │   └── DiffView.kt           # 原文/优化对比视图
│   └── settings/
│       ├── SettingsScreen.kt     # 设置页面
│       └── ConsentScreen.kt      # 数据授权同意页面
│
├── core/                         # 核心引擎
│   ├── mode/
│   │   ├── ModeManager.kt        # 模式管理（普通/手语）
│   │   └── ModeState.kt          # 模式状态定义
│   ├── optimize/
│   │   ├── OptimizeOrchestrator.kt  # 优化编排器
│   │   ├── OptimizeResult.kt        # 结果密封类
│   │   └── FallbackStrategy.kt      # 降级策略
│   └── voice/
│       ├── VoiceRecorder.kt         # 录音管理
│       ├── VoiceOrchestrator.kt     # 语音识别编排
│       └── AudioBufferPool.kt       # 音频缓冲池
│
├── network/                      # 网络层
│   ├── ApiClient.kt              # Retrofit 配置（含证书固定）
│   ├── AuthInterceptor.kt        # 认证拦截器
│   ├── RetryInterceptor.kt       # 重试拦截器
│   ├── NetworkMonitor.kt         # 网络状态监听
│   └── api/
│       ├── OptimizeApi.kt        # 语序优化 API
│       └── VoiceApi.kt           # 语音识别 API
│
├── security/                     # 安全模块
│   ├── CryptoManager.kt          # 加密管理器
│   ├── KeystoreHelper.kt         # Keystore 操作封装
│   ├── ConsentManager.kt         # 用户授权状态管理
│   ├── DataSanitizer.kt          # 数据脱敏工具
│   └── IntegrityChecker.kt       # APK 完整性校验
│
├── storage/                      # 存储层
│   ├── db/
│   │   ├── AppDatabase.kt        # Room 数据库（SQLCipher 加密）
│   │   ├── OfflineQueueDao.kt    # 离线请求队列
│   │   └── UserHabitDao.kt       # 用户习惯数据
│   └── prefs/
│       └── SecurePreferences.kt  # 加密偏好存储
│
└── util/                         # 工具模块
    ├── Result.kt                 # 统一结果封装 (Success/Failure/Loading)
    ├── Logger.kt                 # 安全日志（自动脱敏）
    └── Preconditions.kt          # 前置条件检查工具
```

### 4.2 后端模块结构

```
sign-input-server/
├── gateway/                      # API 网关
│   ├── rate-limiter/             # 限流模块
│   ├── auth-filter/              # 认证过滤
│   └── audit-logger/             # 审计日志
│
├── ai-service/                   # AI 服务
│   ├── optimize/                 # 语序重构服务
│   │   ├── controller/
│   │   ├── service/
│   │   │   ├── OptimizeService.kt
│   │   │   └── FallbackOptimizeService.kt  # 降级服务
│   │   ├── model/                # 模型管理
│   │   └── circuit-breaker/      # 熔断器配置
│   └── voice/                    # 语音识别服务
│       ├── controller/
│       ├── service/
│       │   ├── VoiceService.kt
│       │   └── AudioPreprocessor.kt  # 音频预处理
│       └── model/                # Paraformer 模型封装
│
├── user-service/                 # 用户服务
│   ├── consent/                  # 授权管理
│   ├── profile/                  # 用户画像
│   └── habit/                    # 习惯学习
│
└── common/                       # 公共模块
    ├── security/                 # 安全工具
    ├── exception/                # 统一异常定义
    └── audit/                    # 审计工具
```

### 4.3 模块依赖关系（单向依赖，禁止循环）

```
ui → core → network → security
         → storage → security
         → security
```

**强制规则**：`security` 模块为叶子模块，不依赖任何业务模块。

---

## 5. 安全防护体系

### 5.1 四层安全架构

```
┌────────────────────────────────────────────────┐
│ Layer 4: 审计日志层                              │
│   所有敏感操作留痕 → 不可篡改的审计日志           │
├────────────────────────────────────────────────┤
│ Layer 3: 数据加密层                              │
│   传输加密(TLS 1.3) + 存储加密(AES-256-GCM)     │
│   + 密钥硬件保护(Android Keystore)               │
├────────────────────────────────────────────────┤
│ Layer 2: 权限控制层                              │
│   最小权限原则 + 用户显式授权 + 授权可撤回        │
├────────────────────────────────────────────────┤
│ Layer 1: 输入验证层                              │
│   客户端校验 + 服务端二次校验 + 参数绑定白名单     │
└────────────────────────────────────────────────┘
```

### 5.2 输入验证层

```kotlin
// 设计约定：所有来自用户和网络的输入，100% 不信任

// 客户端输入验证
object InputValidator {
    const val MAX_TEXT_LENGTH = 500        // 单次优化文本上限
    const val MAX_AUDIO_DURATION_MS = 30_000  // 语音最长 30 秒
    const val MAX_AUDIO_SIZE_BYTES = 1_500_000  // 音频最大 1.5MB
    
    fun validateOptimizeInput(text: String): ValidationResult
    fun validateAudioInput(audio: ByteArray, durationMs: Long): ValidationResult
}

// 服务端二次验证（永远不信任客户端）
@Component
class ServerInputValidator {
    fun validateAndSanitize(request: OptimizeRequest): SanitizedRequest
    // 包含: 长度检查、编码检查、注入检测、敏感词过滤
}
```

### 5.3 权限控制层

**Android 权限申请策略（最小必要原则）**：

| 权限 | 用途 | 申请时机 | 必要性 |
|------|------|---------|--------|
| `RECORD_AUDIO` | 语音输入 | 用户首次长按空格时 | 仅 B 类功能需要 |
| `INTERNET` | 云端 AI 处理 | 安装时 (Normal权限) | 核心功能 |
| `VIBRATE` | 触觉反馈 | 安装时 (Normal权限) | 体验增强 |

**不申请的权限**：
- `READ_CONTACTS` - 不需要通讯录
- `ACCESS_FINE_LOCATION` - 不需要位置
- `CAMERA` - 不做手语识别
- `READ_EXTERNAL_STORAGE` - 不读取用户文件

### 5.4 数据加密层

```
┌─ 传输安全 ──────────────────────────────┐
│  TLS 1.3 (最低 TLS 1.2)                │
│  Certificate Pinning (备用证书轮换机制)  │
│  HSTS 强制 HTTPS                         │
└─────────────────────────────────────────┘

┌─ 存储安全 ──────────────────────────────┐
│  Room DB → SQLCipher (AES-256-CBC)       │
│  SharedPreferences → EncryptedSP         │
│  密钥 → Android Keystore (硬件级保护)    │
│  音频临时文件 → 用后立即安全删除          │
└─────────────────────────────────────────┘

┌─ 内存安全 ──────────────────────────────┐
│  敏感字符串用 CharArray 代替 String      │
│  音频 Buffer 用后 zero-fill              │
│  避免敏感数据进入日志                     │
└─────────────────────────────────────────┘
```

### 5.5 审计日志层

```kotlin
// 审计事件分类
enum class AuditEvent {
    CONSENT_GRANTED,      // 用户授予授权
    CONSENT_REVOKED,      // 用户撤回授权
    DATA_UPLOADED,        // 数据上传到云端
    DATA_DELETED,         // 用户数据删除
    OPTIMIZE_REQUESTED,   // 发起语序优化请求
    VOICE_RECORDED,       // 语音录制开始
    VOICE_UPLOADED,       // 语音上传
    AUTH_FAILED,          // 认证失败
    RATE_LIMITED,         // 被限流
}

// 审计日志结构（不可篡改，追加写入）
data class AuditLog(
    val eventId: UUID,
    val timestamp: Instant,
    val event: AuditEvent,
    val userId: String,       // 脱敏后的用户标识
    val deviceId: String,     // 脱敏后的设备标识
    val metadata: Map<String, String>,  // 不含敏感内容
    val checksum: String      // HMAC 校验防篡改
)
```

---

## 6. 容错机制

### 6.1 容错全景图

```
用户输入 → [文本缓冲区] → 网络请求 → [AI 处理] → 返回结果 → [预览栏]
              ↓                ↓           ↓             ↓
           永不丢失          超时控制     熔断降级      优雅展示
           本地持久化        自动重试     本地回退      失败可见
```

### 6.2 网络容错

```kotlin
// 重试策略：指数退避 + 抖动
object RetryPolicy {
    const val MAX_RETRIES = 3
    const val BASE_DELAY_MS = 500L
    const val MAX_DELAY_MS = 5_000L
    
    fun getDelay(attempt: Int): Long {
        val exponential = BASE_DELAY_MS * 2.0.pow(attempt).toLong()
        val jitter = Random.nextLong(0, exponential / 2)
        return min(exponential + jitter, MAX_DELAY_MS)
    }
}

// 超时控制（分层超时）
object TimeoutPolicy {
    const val CONNECT_TIMEOUT_MS = 5_000L      // 连接超时
    const val READ_TIMEOUT_MS = 15_000L        // 读取超时（AI推理耗时）
    const val WRITE_TIMEOUT_MS = 10_000L       // 写入超时（音频上传）
    const val CALL_TIMEOUT_MS = 30_000L        // 整体调用超时
    const val OPTIMIZE_DEADLINE_MS = 20_000L   // 用户体感截止时间
}
```

### 6.3 熔断降级

```
                    ┌──────────┐
                    │  CLOSED  │ ← 正常状态
                    │ (正常)    │
                    └────┬─────┘
                         │ 连续失败 >= 5次
                         ↓
                    ┌──────────┐
                    │   OPEN   │ ← 快速失败，直接走降级
                    │ (熔断)    │   避免雪崩
                    └────┬─────┘
                         │ 30秒后
                         ↓
                    ┌──────────┐
                    │HALF-OPEN │ ← 试探性放行1个请求
                    │ (半开)    │
                    └────┬─────┘
                         │ 成功 → CLOSED
                         │ 失败 → OPEN
```

**降级策略矩阵**：

| 场景 | 主路径 | 降级方案 | 用户感知 |
|------|--------|---------|---------|
| 语序优化-网络中断 | 云端 Qwen API | 直接输出用户原文，提示"优化暂不可用" | 输入不受影响，提示可见 |
| 语序优化-API 超时 | 云端 Qwen API | 超过截止时间自动取消，返回原文 | Toast 提示"优化超时" |
| 语序优化-API 限流 | 云端 Qwen API | 本地缓存热门纠正对，进行简单词序调整 | 提示"使用简化优化" |
| 语音识别-网络中断 | 云端 Paraformer | 本地缓存音频，联网后补发 | 提示"语音已保存，联网后识别" |
| 语音识别-模型故障 | Paraformer 主模型 | 降级到通用 ASR 识别 | 提示"使用标准识别" |
| 键盘基础输入 | — | **任何情况下均可用，零网络依赖** | 无感知 |

### 6.4 数据持久化保障

```kotlin
// 输入文本的缓冲区设计：先持久化，再发请求
class SafeTextBuffer(
    private val dao: OfflineQueueDao,
    private val crypto: CryptoManager
) {
    /**
     * 核心原则：用户输入的每一个字符变更，都先落库再处理。
     * 即使进程被系统 Kill，用户输入也不会丢失。
     */
    suspend fun saveAndOptimize(text: String): OptimizeResult {
        // 1. 先持久化到本地加密数据库
        val record = dao.insert(
            PendingOptimize(
                rawText = crypto.encrypt(text),
                status = Status.PENDING,
                createdAt = Instant.now()
            )
        )
        
        // 2. 再发起网络请求
        return try {
            val result = optimizeApi.optimize(text)
            dao.updateStatus(record.id, Status.COMPLETED)
            OptimizeResult.Success(result)
        } catch (e: Exception) {
            dao.updateStatus(record.id, Status.FAILED)
            OptimizeResult.Fallback(originalText = text, reason = e.classify())
        }
    }
}
```

### 6.5 离线队列机制

```
用户操作 → 加密存入 Room → 网络状态监听器
                                │
                        ┌───────┴───────┐
                        │ 有网络         │ 无网络
                        ↓               ↓
                   按序重放队列       等待网络恢复
                   (FIFO, 去重)      (WorkManager 定期唤醒)
                        │
                        ↓
                   清理已完成记录
                   (保留 7 天审计)
```

---

## 7. 异常处理规范

### 7.1 异常分类体系

```kotlin
// 基础异常层级
sealed class SignInputException(
    val errorCode: String,
    val userMessage: String,       // 可展示给用户的友好消息
    val debugMessage: String,      // 开发调试信息（不上报到用户端）
    cause: Throwable? = null
) : Exception(debugMessage, cause)

// ── 网络层异常 ──
class NetworkUnavailableException : SignInputException(
    errorCode = "NET_001",
    userMessage = "网络连接中断，输入不受影响",
    debugMessage = "No network connectivity detected"
)

class ApiTimeoutException(deadline: Long) : SignInputException(
    errorCode = "NET_002",
    userMessage = "服务响应超时，请稍后重试",
    debugMessage = "API call exceeded deadline: ${deadline}ms"
)

class ApiRateLimitException(retryAfter: Long) : SignInputException(
    errorCode = "NET_003",
    userMessage = "请求过于频繁，请稍等",
    debugMessage = "Rate limited, retry after ${retryAfter}ms"
)

// ── AI 服务异常 ──
class ModelUnavailableException(model: String) : SignInputException(
    errorCode = "AI_001",
    userMessage = "智能优化暂时不可用",
    debugMessage = "Model $model is unavailable"
)

class OptimizeFailedException(reason: String) : SignInputException(
    errorCode = "AI_002",
    userMessage = "优化失败，已保留原文",
    debugMessage = "Optimize failed: $reason"
)

// ── 安全异常 ──
class ConsentRequiredException(scope: String) : SignInputException(
    errorCode = "SEC_001",
    userMessage = "需要您的授权才能使用此功能",
    debugMessage = "Consent required for scope: $scope"
)

class DataIntegrityException(detail: String) : SignInputException(
    errorCode = "SEC_002",
    userMessage = "数据验证异常，请重试",
    debugMessage = "Data integrity check failed: $detail"
)

// ── 录音异常 ──
class AudioPermissionDeniedException : SignInputException(
    errorCode = "AUD_001",
    userMessage = "需要麦克风权限才能使用语音输入",
    debugMessage = "RECORD_AUDIO permission denied"
)

class AudioRecordingFailedException(reason: String) : SignInputException(
    errorCode = "AUD_002",
    userMessage = "录音启动失败，请检查麦克风是否被占用",
    debugMessage = "AudioRecord init failed: $reason"
)
```

### 7.2 异常传播规则

```
                         异常发生
                            │
                ┌───────────┴───────────┐
                │ 可恢复异常              │ 不可恢复异常
                │ (网络超时、限流等)       │ (安全异常、权限异常)
                ↓                        ↓
           执行降级策略               记录审计日志
           返回 Fallback 结果         通知用户
           静默重试                   引导用户操作
                │                        │
                └───────┬────────────────┘
                        ↓
                  统一异常上报
                  (脱敏后上报监控系统)
```

**强制规则**：
1. **禁止吞异常**：任何 `catch` 块必须至少记录日志
2. **禁止泄露堆栈**：用户端永远只看到 `userMessage`，开发信息仅在日志中
3. **禁止异常层穿透**：网络层异常不能直接暴露给 UI 层，必须经过 `Core Engine` 转译

### 7.3 全局兜底

```kotlin
class SignInputCrashHandler : Thread.UncaughtExceptionHandler {
    override fun uncaughtException(thread: Thread, throwable: Throwable) {
        // 1. 保存用户当前输入到本地（最后一次抢救）
        emergencySaveCurrentInput()
        
        // 2. 记录崩溃日志到本地文件
        CrashLogWriter.write(throwable)
        
        // 3. 下次启动时上报（用户授权前提下）
        // 4. 调用系统默认处理器（让系统处理进程）
        defaultHandler?.uncaughtException(thread, throwable)
    }
}
```

---

## 8. 数据合规方案

### 8.1 合规框架

本项目涉及的法规：
- **《个人信息保护法》(PIPL)** - 中国，2021年11月
- **《残疾人保障法》** - 中国
- **《网络安全法》** - 中国
- **GB/T 35273-2020《个人信息安全规范》**

### 8.2 数据分类

| 数据类型 | 敏感等级 | 示例 | 处理要求 |
|---------|---------|------|---------|
| **健康相关信息** | **极高** | 听障状态（隐含于使用模糊语音功能）、语音样本 | PIPL"单独同意"；加密存储；最小保留期 |
| **个人输入内容** | 高 | 用户输入的文字、优化后文字 | 传输加密；不持久化原文于服务端 |
| **语音数据** | **极高** | 用户语音录音 | 单独授权；处理完立即删除；不用于模型训练（除非二次授权） |
| **使用行为数据** | 中 | 功能使用频率、模式切换次数 | 脱敏聚合后方可用于分析 |
| **设备信息** | 低 | 设备型号、系统版本 | 用于兼容性适配 |

### 8.3 用户授权流程

```
首次启动
    │
    ├─→ 展示《隐私政策》摘要（大字、易读版）
    │   * 不使用法律术语
    │   * 图文并茂解释数据用途
    │   * 提供手语视频版说明（P1 阶段）
    │
    ├─→ 基础授权（必选）
    │   "允许输入法联网以获得智能优化功能"
    │   [同意] [不同意 → 仅本地键盘模式]
    │
    ├─→ 语音授权（可选，首次使用语音时触发）
    │   "允许录制语音以进行语音识别"
    │   "您的语音数据仅用于实时识别，处理后立即删除"
    │   [同意] [不同意 → 语音功能不可用]
    │
    └─→ 数据改进授权（可选，独立触发）
        "允许使用脱敏后的使用数据改进服务"
        [同意] [不同意 → 不影响任何功能]
```

### 8.4 数据生命周期管理

```
┌── 采集 ──┬── 传输 ──┬── 处理 ──┬── 存储 ──┬── 销毁 ──┐
│          │          │          │          │          │
│ 最小必要  │ TLS 1.3  │ 用后即删  │ 加密存储  │ 安全擦除  │
│ 用户可见  │ 证书固定  │ 不落盘    │ 最短保留  │ 不可恢复  │
│ 明确授权  │ 不经代理  │ 内存处理  │ 定期清理  │ 日志留痕  │
└──────────┴──────────┴──────────┴──────────┴──────────┘
```

**具体策略**：

| 数据 | 客户端保留 | 服务端保留 | 销毁方式 |
|------|----------|----------|---------|
| 用户输入原文 | 仅内存（不落盘） | 不保留 | 请求结束即清除 |
| 优化结果 | 仅内存（提交到目标应用后清除） | 不保留 | 请求结束即清除 |
| 语音数据 | 录制到临时加密文件 → 上传后立即删除 | 识别完成后立即删除 | 安全擦除(zero-fill) |
| 离线队列 | 加密存储，最长 7 天 | — | 过期自动清理 |
| 用户习惯模型 | 加密存储，本地保留 | 不上传（除非二次授权） | 用户可手动清除 |
| 审计日志 | 本地 30 天 | 服务端 180 天 | 过期自动清理 |

### 8.5 用户权利保障

```kotlin
// 用户数据权利接口
interface UserDataRights {
    /** 查看：用户可查看我们持有的所有个人数据 */
    suspend fun exportMyData(): UserDataPackage
    
    /** 删除：用户可要求删除所有个人数据（不可逆） */
    suspend fun deleteAllMyData(): DeletionConfirmation
    
    /** 撤回授权：用户可随时撤回任何授权 */
    suspend fun revokeConsent(scope: ConsentScope): Unit
    
    /** 可携带：用户可导出数据（标准格式） */
    suspend fun portMyData(format: ExportFormat): ByteArray
}
```

---

## 9. 接口定义

### 9.1 客户端 → 服务端 API

#### 9.1.1 语序优化接口

```
POST /api/v1/optimize
Content-Type: application/json
Authorization: Bearer <token>
X-Request-Id: <uuid>           # 请求追踪ID
X-Device-Id: <hashed-id>       # 脱敏设备ID
X-Consent-Token: <jwt>         # 用户授权凭证

Request:
{
    "raw_text": "饭 吃 我 想",           // 用户原始输入（最长500字符）
    "mode": "sign_logic",                 // "sign_logic" | "normal"
    "context_hint": "restaurant",         // 可选：场景提示
    "client_timestamp": 1710000000000     // 客户端时间戳
}

Response (200 OK):
{
    "request_id": "uuid",
    "optimized_text": "我想吃饭",
    "confidence": 0.92,                   // 优化置信度
    "alternatives": [                     // 备选结果
        { "text": "我想去吃饭", "confidence": 0.85 }
    ],
    "processing_time_ms": 350,
    "model_version": "qwen-2.5-sign-v1"
}

Response (降级 200 OK):                    // AI 服务不可用时的降级响应
{
    "request_id": "uuid",
    "optimized_text": "饭 吃 我 想",      // 返回原文
    "confidence": 0.0,
    "alternatives": [],
    "processing_time_ms": 0,
    "model_version": "fallback",
    "degraded": true,                      // 标记降级
    "degraded_reason": "model_unavailable"
}

Error Responses:
  400 - { "error_code": "VAL_001", "message": "输入文本超过长度限制" }
  401 - { "error_code": "AUTH_001", "message": "认证已过期" }
  403 - { "error_code": "SEC_001", "message": "未获得用户授权" }
  429 - { "error_code": "NET_003", "message": "请求频率超限", "retry_after": 5 }
  500 - { "error_code": "SRV_001", "message": "服务内部错误" }
  503 - { "error_code": "SRV_002", "message": "服务暂不可用", "retry_after": 30 }
```

#### 9.1.2 语音识别接口

```
POST /api/v1/voice/recognize
Content-Type: multipart/form-data
Authorization: Bearer <token>
X-Request-Id: <uuid>
X-Consent-Token: <jwt>          # 必须包含 VOICE 授权范围

Parts:
  audio: <binary>               # PCM/WAV，最大 1.5MB，最长 30s
  metadata: {
      "sample_rate": 16000,
      "channels": 1,
      "encoding": "PCM_16BIT",
      "duration_ms": 5000,
      "client_timestamp": 1710000000000
  }

Response (200 OK):
{
    "request_id": "uuid",
    "transcription": "我想吃饭",
    "confidence": 0.78,
    "alternatives": [
        { "text": "我想吃饱", "confidence": 0.65 },
        { "text": "我想迟饭", "confidence": 0.52 }
    ],
    "processing_time_ms": 800,
    "model_version": "paraformer-sign-v1",
    "audio_quality": "acceptable"         // "good" | "acceptable" | "poor"
}

Error Responses:
  400 - { "error_code": "AUD_003", "message": "音频格式不支持" }
  413 - { "error_code": "AUD_004", "message": "音频文件过大" }
  422 - { "error_code": "AUD_005", "message": "音频质量过低，无法识别" }
```

#### 9.1.3 用户授权管理接口

```
POST /api/v1/consent/grant
{
    "scopes": ["TEXT_OPTIMIZE", "VOICE_RECOGNIZE"],
    "policy_version": "v1.0",
    "granted_at": 1710000000000
}

POST /api/v1/consent/revoke
{
    "scopes": ["VOICE_RECOGNIZE"],
    "revoked_at": 1710000000000
}

GET /api/v1/consent/status
Response:
{
    "consents": [
        { "scope": "TEXT_OPTIMIZE", "granted": true, "granted_at": "..." },
        { "scope": "VOICE_RECOGNIZE", "granted": false }
    ]
}
```

### 9.2 客户端内部关键接口

```kotlin
// ─── 核心编排器 ───
interface OptimizeOrchestrator {
    /**
     * 执行语序优化，保证：
     * 1. 用户输入永不丢失（先持久化再处理）
     * 2. 超时自动降级返回原文
     * 3. 网络异常透明降级
     * 
     * @throws ConsentRequiredException 用户未授权时
     */
    suspend fun optimize(
        rawText: String, 
        mode: InputMode,
        deadline: Duration = 20.seconds
    ): OptimizeResult
}

// 优化结果（密封类，穷举所有可能状态）
sealed class OptimizeResult {
    data class Success(
        val optimizedText: String,
        val confidence: Float,
        val alternatives: List<Alternative>
    ) : OptimizeResult()
    
    data class Fallback(
        val originalText: String,
        val reason: FallbackReason
    ) : OptimizeResult()
    
    data class Error(
        val exception: SignInputException
    ) : OptimizeResult()
}

// ─── 语音录制管理 ───
interface VoiceRecorder {
    /** 
     * 开始录音
     * @throws AudioPermissionDeniedException 权限被拒绝
     * @throws AudioRecordingFailedException 硬件不可用
     * @throws ConsentRequiredException 语音授权未获得
     */
    suspend fun startRecording(): Flow<RecordingState>
    
    suspend fun stopRecording(): AudioData
    
    fun cancelRecording()
}

sealed class RecordingState {
    data class Recording(val amplitudeDb: Float, val durationMs: Long) : RecordingState()
    data class Error(val exception: SignInputException) : RecordingState()
    object Completed : RecordingState()
}

// ─── 输入状态机 ───
interface InputStateMachine {
    val currentState: StateFlow<InputState>
    
    fun onKeyPress(key: KeyEvent)
    fun onModeSwitch(mode: InputMode)
    fun onOptimizeClick()
    fun onVoiceStart()
    fun onVoiceEnd()
    fun onResultAccept()
    fun onResultReject()
}

enum class InputState {
    IDLE,                   // 空闲
    COMPOSING,              // 正在输入（组合状态）
    OPTIMIZING,             // 正在优化（等待 AI）
    PREVIEW_READY,          // 优化结果就绪，待用户确认
    RECORDING,              // 正在录音
    RECOGNIZING,            // 正在识别语音
    ERROR_RECOVERABLE,      // 可恢复错误
    ERROR_DEGRADED,         // 降级模式
}

// ─── 网络状态监听 ───
interface NetworkMonitor {
    val isOnline: StateFlow<Boolean>
    val connectionQuality: StateFlow<ConnectionQuality>
}

enum class ConnectionQuality {
    EXCELLENT,   // 延迟 < 100ms
    GOOD,        // 延迟 100-500ms
    POOR,        // 延迟 500-2000ms
    OFFLINE      // 无连接
}
```

---

## 10. 可维护性设计

### 10.1 日志规范

```kotlin
// 日志等级使用规范
Logger.debug { "State transition: $oldState -> $newState" }   // 开发调试，生产环境关闭
Logger.info  { "Optimize request completed in ${time}ms" }    // 关键业务事件
Logger.warn  { "Network degraded, switching to fallback" }    // 可恢复的异常情况
Logger.error(e) { "Optimize service unavailable" }             // 需要关注的错误
Logger.fatal(e) { "Uncaught exception in IME service" }       // 致命错误

// 自动脱敏规则
// - 用户输入文本 → 替换为 "[INPUT:length=12]"
// - 语音数据 → 替换为 "[AUDIO:duration=5000ms]"
// - 用户 ID → 替换为 hash 值
// - 设备 ID → 替换为 hash 值
```

### 10.2 配置管理

```kotlin
// 所有可调参数通过 Remote Config 管理，无需发版
object RemoteConfig {
    val optimizeTimeoutMs: Long       // 优化超时
    val maxRetries: Int               // 最大重试次数
    val circuitBreakerThreshold: Int  // 熔断阈值
    val maxTextLength: Int            // 文本长度上限
    val maxAudioDurationMs: Long      // 音频时长上限
    val featureFlags: Map<String, Boolean>  // 功能开关
}
```

### 10.3 可测试性设计

```
所有核心组件通过接口定义 → 可 Mock 可替换
                    │
                    ├── OptimizeOrchestrator (接口) ← FakeOptimizeOrchestrator (测试)
                    ├── VoiceRecorder (接口)        ← FakeVoiceRecorder (测试)
                    ├── NetworkMonitor (接口)        ← FakeNetworkMonitor (测试)
                    └── CryptoManager (接口)         ← FakeCryptoManager (测试)

测试分层:
  ├── 单元测试: InputStateMachine, InputValidator, RetryPolicy (JUnit 5)
  ├── 集成测试: API 调用 + 降级逻辑 (MockWebServer)
  └── UI 测试:  键盘交互 + 预览栏 (Compose Testing)
```

---

## 11. 已知权衡

| # | 为稳健性做出的牺牲 | 代价 | 为什么值得 |
|---|-------------------|------|-----------|
| 1 | **语音识别自部署而非调第三方** | 运维成本更高，需要 GPU 服务器 | 听障语音数据极度敏感，自部署是唯一能完全控制数据生命周期的方式 |
| 2 | **所有输入先持久化再处理** | 每次输入多一次 Room 写入（~2ms） | 任何场景下用户输入不丢失。输入法崩溃可恢复。2ms 用户无感知 |
| 3 | **本地数据库使用 SQLCipher 加密** | 相比未加密 Room，读写性能下降约 15-20% | 防止 root 设备上的数据泄露。输入法场景下数据量小，性能影响可忽略 |
| 4 | **证书固定 (Certificate Pinning)** | 证书轮换时需要发版更新（通过备用证书缓解） | 防中间人攻击。配合备用证书策略和 Remote Config 紧急下发，风险可控 |
| 5 | **不在服务端持久化用户输入原文** | 无法做离线的大数据分析 | 最小化数据泄露影响面。模型训练使用脱敏后的聚合数据 |
| 6 | **客户端不使用跨平台框架** | iOS 版需要重新开发 | IME 是系统级服务，原生开发可直接调用安全 API，减少中间层风险 |
| 7 | **API 超时宁短不长（20s 上限）** | 复杂长文优化可能被截断 | 用户等待超过 20s 体验急剧恶化。超时后返回原文，用户可重试 |
| 8 | **禁止明文日志中出现用户输入** | 调试排查更困难 | 防止日志泄露导致的数据安全事故。可通过 request_id 关联加密存储的调试数据 |

---

## 12. 风险点与缓解

### 12.1 技术风险

| # | 风险 | 严重程度 | 可能性 | 缓解措施 |
|---|------|---------|--------|---------|
| T1 | AI 模型输出不可控（幻觉/有害内容） | **高** | 中 | 输出过滤层 + 置信度阈值（< 0.5 不展示）+ 用户确认机制 |
| T2 | 语音识别对听障发音准确率不足 | 高 | **高** | MVP 阶段重点收集反馈；Paraformer 微调；多候选结果供用户选择 |
| T3 | IME Service 被系统 Kill | 中 | 高 | 输入持久化机制 + 快速恢复（savedInstanceState + Room 缓存） |
| T4 | 证书固定导致 HTTPS 连接失败 | 中 | 低 | 备用证书 + Remote Config 紧急更新 + 降级为系统信任链验证 |
| T5 | SQLCipher 密钥丢失导致数据不可读 | **高** | 低 | 密钥存储在 Keystore（硬件保护）；数据本身为缓存性质，丢失可重建 |

### 12.2 合规风险

| # | 风险 | 严重程度 | 缓解措施 |
|---|------|---------|---------|
| C1 | 语音数据被认定为生物识别信息 | **高** | 法务确认分类；实施"单独同意"流程；语音处理完立即删除 |
| C2 | 听障身份属于健康信息泄露 | **高** | 仅使用"手语模式"功能名，不在数据中标记用户为"听障"；服务端不存储健康标签 |
| C3 | 用户输入内容意外存储在服务端日志 | 中 | 服务端日志脱敏规则强制执行；定期审计日志内容；输入内容不进入日志 |
| C4 | 第三方 SDK 偷偷采集数据 | 中 | 严格审查所有第三方依赖；使用 ProGuard 分析调用链；定期做隐私合规扫描 |
| C5 | 残障人士授权"知情同意"的有效性 | 中 | 提供无障碍的授权页面（大字体、高对比度、简明语言）；P1 阶段提供手语视频 |

### 12.3 业务风险

| # | 风险 | 缓解措施 |
|---|------|---------|
| B1 | 云端 AI 成本随用户增长线性上升 | 设计缓存层（相同/相似输入复用结果）；限制单用户调用频率；探索端侧模型 |
| B2 | 用户因等待 AI 处理而弃用 | 严格超时控制；优化预加载；降级策略保证基础可用 |
| B3 | 竞品（搜狗/讯飞）推出类似功能 | 深耕听障社区运营；积累听障语音数据壁垒；建立用户信任 |

---

## 13. 部署架构建议

```
┌─ Production ──────────────────────────────────────┐
│                                                     │
│  ┌─── Availability Zone A ────┐  ┌─── AZ B ────┐  │
│  │  API Gateway (Kong) x2     │  │  Kong x2     │  │
│  │  AI Service x2             │  │  AI Svc x2   │  │
│  │  User Service x2           │  │  User Svc x2 │  │
│  │  Paraformer GPU x1         │  │  GPU x1      │  │
│  └────────────────────────────┘  └──────────────┘  │
│                                                     │
│  ┌─── 数据层 ────────────────────────────────────┐  │
│  │  PostgreSQL (主) ──────── PostgreSQL (从)       │  │
│  │  Redis Cluster (Session + 缓存)                │  │
│  │  Elasticsearch (审计日志，不可变索引)           │  │
│  └────────────────────────────────────────────────┘  │
│                                                     │
│  最小部署: 2 AZ, 总计 ~8 实例 + 2 GPU              │
│  MVP 阶段可简化为单 AZ + 冷备                       │
└─────────────────────────────────────────────────────┘
```

**MVP 阶段简化部署**：
- 单可用区 + 数据库自动备份
- API 服务 2 实例（最小高可用）
- GPU 服务器 1 台（Paraformer）
- 预计月成本：约 8,000 - 15,000 RMB

---

## 附录 A：核心状态机完整定义

```
                          ┌─────────┐
                          │  IDLE   │
                          └────┬────┘
                               │ onKeyPress
                               ↓
                          ┌─────────┐
                     ┌──→ │COMPOSING│ ←──┐
                     │    └────┬────┘    │
                     │         │         │
            onResultReject     │         │ onKeyPress (继续输入)
                     │         │         │
                     │    ┌────┴─────────┘
                     │    │ onOptimizeClick    onVoiceStart
                     │    │                        │
                     │    ↓                        ↓
                     │ ┌──────────┐         ┌───────────┐
                     │ │OPTIMIZING│         │ RECORDING  │
                     │ └────┬─────┘         └─────┬─────┘
                     │      │                     │ onVoiceEnd
                     │      │ success             ↓
                     │      │              ┌─────────────┐
                     │      │              │ RECOGNIZING  │
                     │      │              └──────┬──────┘
                     │      │                     │ success
                     │      ↓                     ↓
                     │ ┌──────────────────────────────┐
                     └─│       PREVIEW_READY          │
                       └──────────┬───────────────────┘
                                  │ onResultAccept
                                  ↓
                            commitText()
                                  │
                                  ↓
                            ┌─────────┐
                            │  IDLE   │
                            └─────────┘
                            
    任何状态 ──(网络异常)──→ ERROR_DEGRADED ──(自动恢复)──→ 原状态
    任何状态 ──(可恢复错误)──→ ERROR_RECOVERABLE ──(重试)──→ 原状态
```

---

> **本文档立场声明**：本方案有意识地牺牲了部分性能和开发效率，换取更高的安全性和可靠性。在红蓝对抗中，我欢迎对性能权衡的挑战——但我坚信，对于服务残障人群的产品，**数据安全和系统稳定性是不可谈判的底线**。
>
> 墨菲定律不是悲观主义，而是工程现实主义。
