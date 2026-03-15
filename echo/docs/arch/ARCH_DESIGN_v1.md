# 架构设计 v1 - 性能优先方案

**架构师**：架构师A（性能导向）  
**文档版本**：v1.0  
**日期**：2026-03-14  
**设计哲学**：慢就是犯罪。能用 O(1) 绝不用 O(n)。缓存是万能的。

---

## 1. 核心设计理念

### 1.1 性能第一原则

| 原则 | 描述 | 量化目标 |
|------|------|---------|
| **延迟即罪恶** | 用户按下"优化"到看到结果，不超过 2 秒 | P95 < 2000ms，P50 < 800ms |
| **键盘必须丝滑** | 按键响应必须在一帧内完成 | 按键反馈 < 16ms（60fps） |
| **网络不可信** | 假设网络随时断开，本地必须能兜底 | 离线降级可用率 100% |
| **内存是廉价的，延迟是昂贵的** | 用空间换时间，激进缓存 | 本地缓存命中率 > 60% |
| **零阻塞主线程** | 所有 I/O、AI 调用均异步，主线程只做 UI 渲染 | 主线程阻塞 = 0 |

### 1.2 关键延迟预算分解

```
用户点击"优化" → 看到结果 ≤ 2000ms 预算分配：
  ├─ 本地预处理（分词/缓存查找）     ：≤ 50ms
  ├─ 网络往返（TCP + TLS 复用）       ：≤ 150ms（长连接复用）
  ├─ 服务端推理                       ：≤ 1500ms
  ├─ 响应解析 + UI 渲染              ：≤ 100ms
  └─ 缓冲余量                        ：200ms

语音识别路径 → 显示结果 ≤ 3000ms：
  ├─ 音频采集 + 本地 VAD 截断        ：实时
  ├─ 音频流式上传（边录边传）        ：与录音并行
  ├─ 服务端 ASR + AI 增强            ：≤ 2500ms
  └─ 结果渲染                        ：≤ 100ms
```

---

## 2. 系统架构图

```
┌─────────────────────────────────────────────────────────────────────┐
│                        Android IME 进程                             │
│  ┌───────────┐  ┌──────────┐  ┌───────────┐  ┌──────────────────┐  │
│  │ KeyboardUI│  │PreviewBar│  │ VoicePanel│  │  ModeToggle      │  │
│  │  (View)   │  │  (View)  │  │  (View)   │  │  (Sign/Normal)   │  │
│  └─────┬─────┘  └────┬─────┘  └─────┬─────┘  └────────┬─────────┘  │
│        │              │              │                  │            │
│  ┌─────┴──────────────┴──────────────┴──────────────────┴─────────┐  │
│  │                    InputController                              │  │
│  │  ┌─────────────┐ ┌──────────────┐ ┌────────────────────────┐   │  │
│  │  │ TextBuffer  │ │ StateManager │ │  EventDispatcher       │   │  │
│  │  │ (Ring Buffer│ │ (FSM, 无锁)  │ │  (Single-Thread Queue) │   │  │
│  │  │  零拷贝)    │ │              │ │                        │   │  │
│  │  └──────┬──────┘ └──────┬───────┘ └───────────┬────────────┘   │  │
│  └─────────┼───────────────┼─────────────────────┼────────────────┘  │
│            │               │                     │                   │
│  ┌─────────┴───────────────┴─────────────────────┴────────────────┐  │
│  │                    OptimizeEngine (异步引擎)                     │  │
│  │  ┌──────────┐  ┌───────────────┐  ┌──────────────────────────┐ │  │
│  │  │ L1 Cache │  │ PreProcessor  │  │  NetworkClient           │ │  │
│  │  │ (LRU     │  │ (本地分词 +   │  │  (OkHttp + HTTP/2       │ │  │
│  │  │  HashMap) │  │  模式匹配)   │  │   长连接 + gRPC Stream) │ │  │
│  │  └────┬─────┘  └───────┬───────┘  └────────────┬─────────────┘ │  │
│  │       │                │                       │               │  │
│  │  ┌────┴────────────────┴───────────────────────┴─────────────┐ │  │
│  │  │                   L2 Cache (SQLite FTS5)                   │ │  │
│  │  │                   本地历史优化结果持久缓存                    │ │  │
│  │  └───────────────────────────────────────────────────────────┘ │  │
│  └────────────────────────────────────────────────────────────────┘  │
│                                                                      │
│  ┌────────────────────────────────────────────────────────────────┐  │
│  │  AudioPipeline (语音处理管线)                                    │  │
│  │  ┌──────────┐  ┌──────────┐  ┌───────────┐  ┌──────────────┐  │  │
│  │  │ AudioCap │→ │ VAD      │→ │ Opus编码  │→ │ StreamUpload │  │  │
│  │  │ (16kHz)  │  │ (WebRTC) │  │ (低延迟)  │  │ (边录边传)   │  │  │
│  │  └──────────┘  └──────────┘  └───────────┘  └──────────────┘  │  │
│  └────────────────────────────────────────────────────────────────┘  │
└──────────────────────────────────┬───────────────────────────────────┘
                                   │ HTTP/2 长连接 / gRPC Stream
                                   │ (TLS 1.3, 0-RTT 恢复)
                                   ▼
┌──────────────────────────────────────────────────────────────────────┐
│                          云端服务集群                                  │
│                                                                      │
│  ┌─────────────────────────────────────────────────────────────────┐ │
│  │  API Gateway (Nginx + OpenResty)                                │ │
│  │  - 速率限制  - JWT 验证  - 请求路由  - gzip/brotli 压缩        │ │
│  └───────────┬─────────────────────────────┬───────────────────────┘ │
│              │                             │                         │
│  ┌───────────▼────────────┐  ┌─────────────▼────────────────────┐   │
│  │  TextOptimize Service  │  │  SpeechRecognize Service         │   │
│  │  (Go, 高并发)          │  │  (Python, GPU 推理)              │   │
│  │                        │  │                                   │   │
│  │  ┌──────────────────┐  │  │  ┌─────────────────────────────┐ │   │
│  │  │ Redis 热点缓存   │  │  │  │ Whisper-Large-V3 (微调版)   │ │   │
│  │  │ (完全匹配 O(1))  │  │  │  │ + 听障发音 LoRA 适配器     │ │   │
│  │  └────────┬─────────┘  │  │  └──────────────┬──────────────┘ │   │
│  │           │             │  │                 │                │   │
│  │  ┌────────▼─────────┐  │  │  ┌──────────────▼──────────────┐ │   │
│  │  │ LLM 推理引擎     │  │  │  │ LLM 后处理（语义增强）      │ │   │
│  │  │ Qwen2.5-7B       │  │  │  │ 同左侧 LLM 引擎            │ │   │
│  │  │ (vLLM, 连续批处理│  │  │  └─────────────────────────────┘ │   │
│  │  │  PagedAttention)  │  │  │                                  │   │
│  │  └──────────────────┘  │  └──────────────────────────────────┘   │
│  └────────────────────────┘                                         │
│                                                                      │
│  ┌─────────────────────────────────────────────────────────────────┐ │
│  │  数据层                                                         │ │
│  │  ┌───────────┐  ┌──────────────┐  ┌────────────────────────┐   │ │
│  │  │ Redis     │  │ PostgreSQL   │  │ S3 / MinIO             │   │ │
│  │  │ 热点缓存  │  │ 用户数据     │  │ 语音样本存储            │   │ │
│  │  │ + 会话    │  │ + 习惯模型   │  │ (异步写入，不阻塞请求)  │   │ │
│  │  └───────────┘  └──────────────┘  └────────────────────────┘   │ │
│  └─────────────────────────────────────────────────────────────────┘ │
└──────────────────────────────────────────────────────────────────────┘
```

---

## 3. 关键技术选型

| 组件 | 选型 | 理由（性能角度） |
|------|------|------------------|
| **Android IME 框架** | 原生 Kotlin + InputMethodService | 零开销，直接操作 InputConnection，无跨桥延迟。Compose 仅用于设置页面 |
| **键盘渲染** | 自定义 View + Canvas 直绘 | 跳过 View 层级遍历，单次 `onDraw()` 完成全部按键渲染，保证 16ms 帧预算 |
| **本地缓存 L1** | LruCache (内存) | O(1) 读写，Android 原生，零依赖。容量按可用内存 1/8 动态分配 |
| **本地缓存 L2** | SQLite + FTS5 | 全文检索索引，模糊匹配历史优化结果，冷启动后快速恢复 L1 |
| **网络层** | OkHttp 4 + HTTP/2 + gRPC | 连接复用，多路复用，头部压缩。语音流用 gRPC bidirectional stream |
| **音频采集** | AudioRecord (16kHz/16bit/Mono) | 最低延迟的 Android 音频 API，跳过 MediaRecorder 的编码开销 |
| **音频编码** | Opus (Native NDK) | 20ms 帧长，6-12kbps 码率，延迟仅 26.5ms，专为实时语音设计 |
| **VAD** | WebRTC VAD (NDK 移植) | 极低 CPU 占用 (<1%)，30ms 帧判决，精准切分有效语音段 |
| **序列化** | Protocol Buffers | 比 JSON 体积小 3-10x，解析速度快 20-100x，gRPC 原生支持 |
| **API Gateway** | Nginx + OpenResty (Lua) | C 级性能，10K+ 并发连接，Lua 脚本实现轻量认证/限流 |
| **文本优化服务** | Go (Gin) | goroutine 原生并发，单实例轻松 10K QPS，内存占用低 |
| **语音识别模型** | Whisper-Large-V3 + LoRA | 多语言 ASR 基座 + 听障发音微调适配器，热加载不中断服务 |
| **LLM 推理** | Qwen2.5-7B via vLLM | PagedAttention 节省 GPU 显存，连续批处理提升吞吐 3-5x |
| **服务端缓存** | Redis 7 (Cluster) | 亚毫秒级响应，Pipeline 批处理，热点优化结果 O(1) 命中 |
| **用户数据** | PostgreSQL 16 | JSONB 存储用户习惯模型，GIN 索引加速查询 |
| **容器编排** | Kubernetes (K8s) | GPU 节点 HPA 自动扩缩，推理负载弹性伸缩 |

---

## 4. 模块划分

### 4.1 客户端模块

```
sign-input-app/
├── ime-core/                    # IME 核心引擎（性能热路径）
│   ├── InputController          # 输入事件中枢，单线程事件队列
│   ├── TextBuffer               # 环形缓冲区，零拷贝文本管理
│   ├── StateManager             # 有限状态机（Normal/Sign/Voice）
│   └── KeyEventProcessor        # 按键事件处理，< 1ms 响应
│
├── optimize/                    # 优化引擎
│   ├── OptimizeEngine           # 异步优化调度器
│   ├── CacheManager             # L1(LRU) + L2(SQLite) 二级缓存
│   ├── PreProcessor             # 本地预处理（分词、模式匹配）
│   └── FallbackEngine           # 离线降级引擎（规则引擎）
│
├── voice/                       # 语音管线
│   ├── AudioCaptureService      # 音频采集（独立线程）
│   ├── VadProcessor             # VAD 端点检测（NDK）
│   ├── OpusEncoder              # Opus 编码（NDK）
│   └── StreamUploader           # gRPC 流式上传
│
├── network/                     # 网络层
│   ├── ApiClient                # HTTP/2 + gRPC 客户端
│   ├── ConnectionPool           # 长连接池管理
│   ├── RetryPolicy              # 指数退避重试
│   └── RequestQueue             # 请求优先级队列
│
├── ui/                          # UI 层（轻量）
│   ├── KeyboardView             # Canvas 直绘键盘
│   ├── PreviewBarView           # 预览栏视图
│   ├── VoiceIndicatorView       # 语音动效
│   └── SettingsActivity         # 设置页（Jetpack Compose）
│
└── data/                        # 本地数据
    ├── UserProfileStore         # 用户习惯数据（DataStore）
    ├── OptimizeCacheDb          # 优化缓存数据库
    └── ConsentManager           # 用户授权管理
```

### 4.2 服务端模块

```
cloud-services/
├── gateway/                     # API 网关
│   ├── nginx.conf               # 反向代理 + 负载均衡
│   ├── lua/rate_limiter.lua     # 令牌桶限流
│   └── lua/auth.lua             # JWT 轻量验证
│
├── text-optimize-svc/           # 文本优化服务 (Go)
│   ├── handler/                 # 请求处理器
│   ├── cache/                   # Redis 缓存层
│   ├── llm/                     # LLM 推理客户端
│   └── prompt/                  # Prompt 模板管理
│
├── speech-svc/                  # 语音识别服务 (Python)
│   ├── asr/                     # Whisper + LoRA 推理
│   ├── stream/                  # gRPC 流式处理
│   └── enhance/                 # LLM 语义增强后处理
│
├── user-svc/                    # 用户服务 (Go)
│   ├── auth/                    # 注册/登录/授权
│   ├── profile/                 # 用户习惯模型
│   └── consent/                 # 数据授权管理
│
└── infra/                       # 基础设施
    ├── k8s/                     # K8s 编排配置
    ├── monitoring/              # Prometheus + Grafana
    └── logging/                 # ELK 日志链路
```

---

## 5. 核心数据结构设计

### 5.1 客户端核心数据结构

```kotlin
/**
 * 极简文本缓冲区 - 环形缓冲区实现
 * 为什么不用 StringBuilder？因为 StringBuilder 在频繁插入删除时会触发数组拷贝。
 * 环形缓冲区 O(1) 追加，O(1) 删除尾部，零拷贝。
 */
class RingTextBuffer(capacity: Int = 256) {
    private val buf = CharArray(capacity)
    private var head = 0
    private var tail = 0
    private var size = 0

    fun append(c: Char)           // O(1)
    fun deleteLast(): Char        // O(1)
    fun snapshot(): CharSequence  // O(n) 但只在提交时调用
    fun clear()                   // O(1)
}

/**
 * 输入法状态机 - 有限状态，零分配切换
 * 枚举内联，无装箱开销
 */
enum class ImeState {
    NORMAL_IDLE,         // 普通模式-空闲
    NORMAL_COMPOSING,    // 普通模式-输入中
    SIGN_IDLE,           // 手语模式-空闲
    SIGN_COMPOSING,      // 手语模式-输入中
    SIGN_OPTIMIZING,     // 手语模式-优化请求中
    SIGN_PREVIEW,        // 手语模式-预览优化结果
    VOICE_RECORDING,     // 语音录入中
    VOICE_RECOGNIZING,   // 语音识别中
    VOICE_PREVIEW        // 语音结果预览
}

/**
 * 优化请求 - 极简结构，Protobuf 序列化
 */
data class OptimizeRequest(
    val text: String,           // 原始输入文本
    val mode: OptMode,          // SIGN_REORDER | VOICE_ENHANCE
    val ctx: String?,           // 上下文（前文最近50字，用于连贯性）
    val uid: Long,              // 用户ID (snowflake)
    val ts: Long                // 时间戳（毫秒）
)

data class OptimizeResponse(
    val original: String,       // 原文回显
    val optimized: String,      // 优化结果
    val confidence: Float,      // 置信度 0-1
    val latencyMs: Int,         // 服务端处理耗时
    val cached: Boolean         // 是否缓存命中
)

/**
 * L1 缓存条目 - 按 text+mode 做 key 的 hash
 * 缓存策略：完全匹配 O(1)
 */
data class CacheEntry(
    val key: Long,              // MurmurHash3 of (text + mode)
    val optimized: String,
    val confidence: Float,
    val hitCount: Int,          // 命中计数（热度排序）
    val createdAt: Long
)
```

### 5.2 服务端核心数据结构

```go
// 文本优化请求（Go 服务端）
type OptimizeReq struct {
    Text    string `json:"t" protobuf:"bytes,1"`    // 极简字段名
    Mode    uint8  `json:"m" protobuf:"varint,2"`
    Context string `json:"c" protobuf:"bytes,3"`
    UID     int64  `json:"u" protobuf:"varint,4"`
    TS      int64  `json:"ts" protobuf:"varint,5"`
}

// Redis 缓存 Key 设计
// 格式: opt:{mode}:{murmurhash3(text)}
// 例如: opt:1:a3f2b891
// TTL: 24h, LRU 淘汰

// LLM Prompt 模板（预编译，避免运行时字符串拼接）
type PromptTemplate struct {
    ID        string
    Template  []byte          // 预编译模板，零分配渲染
    Variables []string        // 变量占位符列表
}

// 用户习惯模型（PostgreSQL JSONB）
type UserProfile struct {
    UID           int64
    FreqPhrases   map[string]int32  // 高频短语 -> 使用次数
    CorrectionMap map[string]string // 个人纠正映射
    VoiceFeatures []float32         // 语音特征向量（未来个性化 ASR）
    UpdatedAt     int64
}
```

### 5.3 关键数据流

```
【文本优化路径 - 热路径，性能最敏感】

用户输入 "我 饭 吃 想" (手语语序)
  │
  ▼
KeyEventProcessor.onKey()          // < 1ms
  │ 追加到 RingTextBuffer
  ▼
用户点击 [优化] 按钮
  │
  ▼
OptimizeEngine.optimize(text)      // 异步，不阻塞 UI 线程
  │
  ├─→ L1 Cache 查找 (LRU HashMap)  // O(1), < 0.1ms
  │   ├─ HIT  → 直接返回           // 总耗时 < 10ms !!
  │   └─ MISS ↓
  │
  ├─→ L2 Cache 查找 (SQLite FTS5)  // 模糊匹配, < 5ms
  │   ├─ HIT  → 返回 + 异步写回 L1
  │   └─ MISS ↓
  │
  ├─→ PreProcessor.preprocess()     // 本地分词 + 特征提取, < 30ms
  │
  ├─→ NetworkClient.post()          // HTTP/2 长连接
  │   │
  │   ▼ ─── 网络边界 ───
  │   Gateway → TextOptimizeSvc
  │     ├─→ Redis 缓存查找           // O(1), < 1ms
  │     │   ├─ HIT → 返回
  │     │   └─ MISS ↓
  │     ├─→ LLM 推理 (vLLM)         // ~1000-1500ms
  │     ├─→ 异步写入 Redis
  │     └─→ 返回结果
  │   ◄── 网络边界 ───
  │
  ├─→ 异步写入 L1 + L2 缓存
  │
  ▼
PreviewBar 显示优化结果              // UI 线程渲染, < 16ms
  "我想吃饭"


【语音识别路径 - 流式处理，边录边传】

用户长按空格键
  │
  ▼
AudioCaptureService.start()         // 独立高优先级线程
  │ 16kHz 16bit Mono PCM
  ▼
VadProcessor.process(frame)         // NDK, 每 30ms 一帧
  │ 过滤静音段
  ▼
OpusEncoder.encode(frame)           // NDK, 20ms 帧, ~10kbps
  │
  ▼
StreamUploader.send(packet)         // gRPC stream, 边录边传
  │
  ▼ ─── 网络边界 ───
  SpeechSvc.StreamRecognize()
    ├─→ Whisper 流式推理            // 增量解码
    ├─→ LLM 语义增强               // 后处理
    └─→ 流式返回中间/最终结果
  ◄── 网络边界 ───
  │
  ▼
PreviewBar 实时显示识别结果
```

---

## 6. 性能优化策略

### 6.1 多级缓存策略（核心武器）

```
┌─────────────────────────────────────────────────┐
│                  缓存金字塔                       │
│                                                   │
│  L1: 内存 LRU Cache (客户端)                      │
│  ├─ 容量: maxMemory/8 (~32MB)                     │
│  ├─ 命中耗时: < 0.1ms                             │
│  ├─ 预期命中率: 30-40%                             │
│  └─ 策略: 精确匹配, MurmurHash3 key              │
│                                                   │
│  L2: SQLite FTS5 (客户端)                         │
│  ├─ 容量: 50MB 本地存储                            │
│  ├─ 命中耗时: < 5ms                               │
│  ├─ 预期命中率: 15-25%（含模糊匹配）               │
│  └─ 策略: 全文检索, 相似输入匹配                   │
│                                                   │
│  L3: Redis Cluster (服务端)                       │
│  ├─ 容量: 10GB+, 热点数据                         │
│  ├─ 命中耗时: < 2ms (含网络)                      │
│  ├─ 预期命中率: 20-30%（跨用户共享）               │
│  └─ 策略: 精确匹配, TTL 24h, LRU 淘汰            │
│                                                   │
│  L4: LLM 推理 (服务端)                            │
│  ├─ 耗时: 1000-1500ms                             │
│  ├─ 命中率: N/A (兜底层)                           │
│  └─ 结果异步回写 L1-L3                            │
│                                                   │
│  综合缓存命中率预期: 65-80%                        │
│  缓存命中时端到端延迟: < 50ms (L1) / < 200ms (L3) │
└─────────────────────────────────────────────────┘
```

### 6.2 网络优化

| 策略 | 实现 | 收益 |
|------|------|------|
| HTTP/2 长连接复用 | OkHttp ConnectionPool, keepAlive=5min | 省去 TCP+TLS 握手 ~200ms |
| TLS 1.3 + 0-RTT | 首次连接后缓存 session ticket | 后续连接恢复 0-RTT |
| Protobuf 序列化 | 替代 JSON | 体积减小 3-10x，解析加速 20x |
| Brotli 压缩 | 服务端响应 Content-Encoding: br | 比 gzip 再小 15-25% |
| 请求合并 | 200ms debounce 窗口内的多次优化合并 | 减少请求数 |
| 连接预热 | App 启动时即建立到 Gateway 的连接 | 首次请求无连接延迟 |

### 6.3 客户端性能优化

| 策略 | 实现 | 收益 |
|------|------|------|
| Canvas 直绘键盘 | 跳过 XML inflate + View 树 | 键盘渲染 < 8ms |
| 按键池化 | 预分配 KeyEvent 对象池 | 零 GC 压力 |
| 异步优化引擎 | Kotlin Coroutines + Dispatchers.IO | 主线程零阻塞 |
| 内存映射预加载 | mmap 加载词典/缓存 | 启动速度提升，按需分页 |
| NDK 音频处理 | VAD + Opus 编码走 native | CPU 占用降低 70% |
| 预测性预取 | 基于输入模式预加载可能的优化结果 | 命中时体验瞬时 |

### 6.4 服务端性能优化

| 策略 | 实现 | 收益 |
|------|------|------|
| vLLM 连续批处理 | PagedAttention + Continuous Batching | GPU 利用率 > 90% |
| Prompt 缓存 | KV-Cache 复用相同 system prompt | 推理延迟降低 30% |
| Go goroutine 池 | 预分配 worker pool | 避免 goroutine 爆炸 |
| Redis Pipeline | 批量缓存操作 | 减少 RTT |
| 异步日志 | 日志写入独立 channel，批量落盘 | 请求路径零 I/O |
| 优雅降级 | LLM 超时 → 返回规则引擎结果 | 保证 SLA |

### 6.5 离线降级方案

```
网络不可用时的降级策略：

1. 文本优化降级：
   ├─ 优先：L1/L2 本地缓存查找
   ├─ 次选：本地规则引擎（预置 200+ 条手语→中文映射规则）
   │        - SOV → SVO 语序转换规则
   │        - 常见省略词补全规则
   │        - 基于 n-gram 的简单重排
   └─ 兜底：提示用户当前为离线模式，显示原文

2. 语音识别降级：
   ├─ 方案：集成 Vosk 离线 ASR 模型（~50MB）
   │        - 中文小模型，准确率约 70%
   │        - 无听障适配，但基础可用
   └─ 兜底：提示语音功能需联网

3. 降级透明性：
   └─ UI 状态栏显示连接状态图标
       - 绿色：云端在线
       - 黄色：离线降级中
       - 红色：功能不可用
```

---

## 7. 并发模型

### 7.1 客户端线程模型

```
┌──────────────────────────────────────────────┐
│  Android IME 进程线程模型                      │
│                                               │
│  [Main Thread] ──── UI 渲染 + 按键事件        │
│       │              唯一职责：16ms 帧渲染     │
│       │              禁止任何 I/O 操作         │
│       │                                       │
│  [IO Dispatcher] ── 网络请求 + 缓存读写       │
│       │              Coroutine 线程池          │
│       │              默认 64 线程              │
│       │                                       │
│  [Audio Thread] ─── 高优先级音频采集           │
│       │              Process.THREAD_PRIORITY_  │
│       │              URGENT_AUDIO (-19)        │
│       │                                       │
│  [NDK Thread] ───── VAD + Opus 编码           │
│                      native 线程，独立 GC      │
└──────────────────────────────────────────────┘

关键约束：
- Main Thread 上的操作 ≤ 4ms（留 12ms 给系统渲染）
- 所有缓存查找在 IO Dispatcher 上执行后 withContext(Main) 回调
- Audio Thread 使用 SCHED_FIFO 实时调度
- NDK Thread 不触发 Java GC
```

### 7.2 服务端并发模型

```
┌────────────────────────────────────────────────┐
│  Go TextOptimize Service                        │
│                                                 │
│  Gin HTTP Handler                               │
│    └─→ goroutine per request                    │
│         ├─→ Redis GET (async, channel)          │
│         │   ├─ HIT: respond immediately         │
│         │   └─ MISS: ↓                          │
│         ├─→ LLM Inference Client                │
│         │   ├─ gRPC call to vLLM                │
│         │   ├─ timeout: 3s (hard kill)          │
│         │   └─ circuit breaker: 50% fail → open │
│         ├─→ Redis SET (fire-and-forget)         │
│         └─→ respond                             │
│                                                 │
│  Concurrency Control:                           │
│  - Max goroutines: 10,000                       │
│  - LLM concurrent slots: 128 (GPU bound)       │
│  - Redis connection pool: 256                   │
│  - Request timeout: 5s                          │
│  - Graceful degradation at >80% capacity        │
└────────────────────────────────────────────────┘

┌────────────────────────────────────────────────┐
│  Python SpeechRecognize Service                 │
│                                                 │
│  gRPC StreamHandler (asyncio)                   │
│    └─→ 每个流一个 asyncio task                   │
│         ├─→ 音频帧累积到 VAD 判定结束            │
│         ├─→ Whisper 推理 (GPU, batch queue)      │
│         │   └─ 动态 batch: 1-16 (延迟优先)      │
│         ├─→ LLM 语义增强                         │
│         └─→ 流式返回结果                         │
│                                                 │
│  GPU 资源管理:                                   │
│  - Whisper: 1x A10G (24GB VRAM)                 │
│  - Qwen2.5-7B: 1x A10G (AWQ 4bit 量化)         │
│  - 弹性扩缩: 1-4 replicas (HPA on GPU util)    │
└────────────────────────────────────────────────┘
```

---

## 8. 接口设计

### 8.1 核心 API 接口

```protobuf
// ===== Proto 定义 =====

syntax = "proto3";
package signinput.v1;

// 文本优化服务
service TextOptimizeService {
  // 单次优化请求
  rpc Optimize(OptimizeRequest) returns (OptimizeResponse);
  // 批量优化（预取场景）
  rpc BatchOptimize(BatchOptimizeRequest) returns (BatchOptimizeResponse);
}

// 语音识别服务
service SpeechService {
  // 流式语音识别
  rpc StreamRecognize(stream AudioChunk) returns (stream RecognizeResult);
}

// 用户服务
service UserService {
  rpc Register(RegisterRequest) returns (AuthResponse);
  rpc Login(LoginRequest) returns (AuthResponse);
  rpc UpdateProfile(ProfileUpdateRequest) returns (ProfileResponse);
  rpc SyncPhrases(PhraseSyncRequest) returns (PhraseSyncResponse);
}

// ===== 消息定义 =====

message OptimizeRequest {
  string text = 1;                // 原始文本，max 500 chars
  OptMode mode = 2;               // SIGN_REORDER=1, VOICE_ENHANCE=2
  string context = 3;             // 上下文（前文最近50字）
  int64 timestamp = 4;
}

message OptimizeResponse {
  string original = 1;
  string optimized = 2;
  float confidence = 3;           // 0.0 - 1.0
  int32 latency_ms = 4;           // 服务端处理耗时
  bool cached = 5;                // 是否缓存命中
}

enum OptMode {
  OPT_MODE_UNSPECIFIED = 0;
  SIGN_REORDER = 1;               // 手语语序重构
  VOICE_ENHANCE = 2;              // 语音识别增强
}

message AudioChunk {
  bytes data = 1;                 // Opus 编码帧, ~20ms
  int32 sequence = 2;             // 帧序号
  bool is_final = 3;              // 是否最后一帧
}

message RecognizeResult {
  string text = 1;                // 识别文本
  bool is_final = 2;              // 是否最终结果
  float confidence = 3;
  int32 latency_ms = 4;
}
```

### 8.2 REST 降级接口（当 gRPC 不可用时）

```
POST /api/v1/optimize
Content-Type: application/json
Authorization: Bearer <jwt>

Request:
{
  "t": "我 饭 吃 想",        // 极简字段名，省流量
  "m": 1,                    // 1=SIGN_REORDER, 2=VOICE_ENHANCE
  "c": "今天中午",            // context
  "ts": 1710403200000
}

Response:
{
  "o": "我 饭 吃 想",        // original
  "r": "我想吃饭",            // result
  "cf": 0.95,                // confidence
  "lt": 823,                 // latency_ms
  "ch": false                // cached
}

POST /api/v1/speech/recognize
Content-Type: application/octet-stream
X-Audio-Format: opus
X-Is-Final: true

Body: <binary opus data>

Response:
{
  "t": "你好，我想点一杯咖啡",
  "cf": 0.82,
  "lt": 1547
}
```

### 8.3 性能相关 HTTP Headers

```
请求头:
  X-Client-Version: 1.0.0
  X-Device-Model: Pixel7
  X-Network-Type: wifi|4g|5g         // 服务端据此调整响应策略
  X-Cache-Hint: prefer-cached        // 优先返回缓存结果
  Accept-Encoding: br, gzip          // 优先 Brotli

响应头:
  X-Server-Timing: cache=0.5,llm=823,total=850
  X-Cache-Status: HIT|MISS|BYPASS
  Cache-Control: private, max-age=86400
```

---

## 9. 部署方案

### 9.1 架构部署图

```
┌─────────────────────────────────────────────────────────┐
│                    云端部署 (阿里云)                       │
│                                                          │
│  ┌─────────────────────────────────────────────────────┐ │
│  │  CDN (阿里云CDN)                                     │ │
│  │  - 静态资源加速                                       │ │
│  │  - APK 下载加速                                       │ │
│  └────────────────────────┬────────────────────────────┘ │
│                           │                               │
│  ┌────────────────────────▼────────────────────────────┐ │
│  │  SLB (负载均衡)                                      │ │
│  │  - L4 TCP 负载均衡                                    │ │
│  │  - 会话保持 (hash by uid)                             │ │
│  └────────────────────────┬────────────────────────────┘ │
│                           │                               │
│  ┌────────────────────────▼────────────────────────────┐ │
│  │  K8s Cluster (ACK)                                   │ │
│  │                                                      │ │
│  │  Namespace: signinput-prod                           │ │
│  │  ┌──────────────────────────────────────────────┐   │ │
│  │  │ Gateway Pod x2                                │   │ │
│  │  │ (Nginx + OpenResty, 2C4G)                     │   │ │
│  │  └──────────┬──────────────────────┬────────────┘   │ │
│  │             │                      │                 │ │
│  │  ┌──────────▼──────────┐ ┌────────▼─────────────┐  │ │
│  │  │ text-optimize x3    │ │ speech-svc x2         │  │ │
│  │  │ (Go, 2C4G)          │ │ (Python, 4C16G+GPU)  │  │ │
│  │  │ HPA: 2-8 pods       │ │ HPA: 1-4 pods        │  │ │
│  │  └──────────┬──────────┘ └────────┬─────────────┘  │ │
│  │             │                      │                 │ │
│  │  ┌──────────▼──────────────────────▼────────────┐   │ │
│  │  │ user-svc x2 (Go, 1C2G)                       │   │ │
│  │  └──────────────────────┬───────────────────────┘   │ │
│  │                         │                            │ │
│  │  ┌──────────────────────▼───────────────────────┐   │ │
│  │  │ 数据层                                        │   │ │
│  │  │ Redis Cluster (3主3从, 6GB)                   │   │ │
│  │  │ PostgreSQL RDS (2C8G, 主从)                   │   │ │
│  │  │ OSS (语音样本存储)                             │   │ │
│  │  └──────────────────────────────────────────────┘   │ │
│  │                                                      │ │
│  │  ┌──────────────────────────────────────────────┐   │ │
│  │  │ GPU 节点池                                    │   │ │
│  │  │ - vLLM (Qwen2.5-7B AWQ): 1x A10G             │   │ │
│  │  │ - Whisper-V3 + LoRA: 1x A10G                  │   │ │
│  │  │ - 弹性: min=1, max=4 (按 GPU 利用率扩缩)     │   │ │
│  │  └──────────────────────────────────────────────┘   │ │
│  │                                                      │ │
│  │  ┌──────────────────────────────────────────────┐   │ │
│  │  │ 可观测性                                      │   │ │
│  │  │ Prometheus + Grafana (监控告警)                │   │ │
│  │  │ Jaeger (分布式链路追踪)                        │   │ │
│  │  │ ELK (日志聚合)                                 │   │ │
│  │  └──────────────────────────────────────────────┘   │ │
│  └──────────────────────────────────────────────────────┘ │
└──────────────────────────────────────────────────────────┘
```

### 9.2 MVP 阶段资源预估

| 资源 | 规格 | 月成本预估 | 说明 |
|------|------|-----------|------|
| K8s 集群 (ACK) | 3 worker 节点 (4C16G) | ~3000 CNY | 常规计算节点 |
| GPU 节点 | 2x A10G (24GB) | ~8000 CNY | 1 台 LLM，1 台 ASR |
| Redis | 6GB 集群版 | ~800 CNY | 热点缓存 |
| PostgreSQL RDS | 2C8G 主从 | ~1200 CNY | 用户数据 |
| SLB + 带宽 | 按量 100Mbps | ~500 CNY | 负载均衡 |
| OSS | 500GB | ~100 CNY | 语音样本 |
| CDN | 1TB/月 | ~200 CNY | APK + 静态资源 |
| **总计** | | **~13,800 CNY/月** | MVP 阶段 |

### 9.3 扩容策略

```
扩容触发条件:
  - CPU > 70% 持续 2 分钟 → 水平扩容 +1 pod
  - GPU 利用率 > 80% 持续 5 分钟 → 扩容 GPU 节点
  - P95 延迟 > 2500ms 持续 1 分钟 → 紧急扩容
  - Redis 内存 > 80% → 扩容或调整 TTL

缩容策略:
  - CPU < 30% 持续 10 分钟 → 缩容 -1 pod (min 保留)
  - 夜间 (00:00-06:00) → 最小副本数运行
```

---

## 10. 性能指标预估

### 10.1 核心指标目标

| 指标 | 目标值 | 测量方式 |
|------|--------|---------|
| 文本优化 E2E 延迟 (P50) | < 800ms | 客户端打点，含网络 |
| 文本优化 E2E 延迟 (P95) | < 2000ms | 客户端打点，含网络 |
| 文本优化 E2E 延迟（缓存命中） | < 50ms (L1) / < 200ms (L3) | 客户端打点 |
| 语音识别 E2E 延迟 (P95) | < 3000ms | 从说完到出结果 |
| 键盘按键响应 | < 16ms | Systrace |
| 键盘首次渲染 | < 200ms | Activity.onWindowFocusChanged |
| 客户端内存占用 | < 80MB | Android Profiler |
| 客户端 CPU 占用（空闲） | < 3% | 非录音时 |
| 客户端 CPU 占用（录音时） | < 15% | 含 VAD + Opus |
| 服务端单实例 QPS | > 5000 | Go 文本服务，缓存命中 |
| 服务端 LLM 推理 QPS | > 50 | 单 A10G，batch=16 |
| 缓存综合命中率 | > 65% | L1+L2+L3 合计 |
| 可用性 | > 99.5% | 月维度 |

### 10.2 容量规划

```
MVP 阶段预估:
  - DAU: 1,000 - 5,000
  - 人均日优化次数: ~30 次
  - 日优化请求量: 30,000 - 150,000
  - 峰值 QPS: ~50 (按日活5000, 峰值系数3x)
  - 语音请求占比: ~20%
  - 语音峰值 QPS: ~10

当前架构可支撑:
  - 文本优化: 5000 QPS (单 Go 实例, 缓存命中)
  - 文本优化: 50 QPS (LLM 推理, 单 A10G)
  - 语音识别: 16 并发流 (单 A10G, Whisper batch)
  - 结论: MVP 资源充裕，峰值仅使用 1-5% 容量
  - 这意味着可以先用更小规格降低成本
```

---

## 11. 已知权衡

### 11.1 为性能牺牲的部分

| 牺牲项 | 具体内容 | 性能收益 | 风险等级 |
|--------|---------|---------|---------|
| **代码可读性** | Canvas 直绘键盘代码复杂度高，不如 XML 布局直观 | 渲染速度提升 3-5x | 中 - 增加维护成本 |
| **协议可读性** | Protobuf 二进制协议，调试不如 JSON 直观 | 传输体积减少 3-10x | 低 - 有工具支持 |
| **开发效率** | 原生 Kotlin 开发比 Flutter/RN 慢 2-3x | 零跨桥开销，极致性能 | 高 - 影响迭代速度 |
| **离线准确率** | 离线规则引擎准确率仅约 50-60% | 100% 可用性 | 中 - 用户体验降级 |
| **缓存一致性** | 缓存可能返回旧的优化结果 | 65%+ 请求免推理 | 低 - 优化结果无强一致要求 |
| **内存占用** | 激进缓存增加 ~30MB 内存占用 | 缓存命中延迟 < 1ms | 低 - 现代设备内存充足 |
| **APK 体积** | NDK 库 + Vosk 离线模型增加 ~60MB | NDK 性能 + 离线能力 | 中 - 影响下载转化率 |

### 11.2 架构决策记录 (ADR)

| # | 决策 | 选择 | 备选方案 | 选择理由 |
|---|------|------|---------|---------|
| ADR-001 | 客户端框架 | 原生 Kotlin | Flutter, React Native | IME 是系统级服务，跨平台框架的桥接延迟不可接受。原生 InputMethodService 是唯一零开销方案 |
| ADR-002 | 键盘渲染 | Canvas 直绘 | XML Layout, Compose | 跳过 View 树遍历和 measure/layout 流程，单帧内完成全部渲染 |
| ADR-003 | 通信协议 | gRPC + Protobuf | REST + JSON | 二进制协议体积小、解析快。gRPC 原生支持双向流，语音场景必需 |
| ADR-004 | LLM 选型 | Qwen2.5-7B | GPT-4o, Claude, 72B | 7B 模型在 A10G 上推理延迟 < 1.5s，中文任务准确率满足需求。大模型延迟不可接受 |
| ADR-005 | ASR 选型 | Whisper-V3 + LoRA | Paraformer, 讯飞 API | 开源可微调，LoRA 适配听障发音，不依赖第三方 API 限速 |
| ADR-006 | 缓存策略 | 四级缓存 | 单级 Redis | 多级缓存将 65%+ 请求在本地解决，极大降低服务端负载和延迟 |
| ADR-007 | 服务端语言 | Go (文本服务) | Java, Rust | Go 原生并发模型适合 I/O 密集型服务，开发效率高于 Rust，性能远优于 Java |

---

## 12. 风险点

### 12.1 技术风险

| 风险 | 概率 | 影响 | 缓解措施 |
|------|------|------|---------|
| **LLM 推理延迟超标** | 中 | 高 - 核心体验指标无法达成 | 1) vLLM 连续批处理优化 2) 模型量化(AWQ 4bit) 3) Prompt 精简 4) 超时降级到规则引擎 |
| **听障语音 ASR 准确率不足** | 高 | 高 - B类用户核心功能不可用 | 1) 收集听障语音数据集 2) LoRA 微调 Whisper 3) LLM 后处理语义增强 4) 多候选+用户选择 |
| **缓存命中率低于预期** | 中 | 中 - 服务端负载增加 | 1) 模糊匹配扩大命中范围 2) 高频短语预热缓存 3) 跨用户共享热点缓存 |
| **网络条件差（地铁/电梯）** | 高 | 中 - 功能不可用 | 1) 离线规则引擎降级 2) 请求重试+指数退避 3) 弱网下自动压缩请求 |
| **GPU 成本超预算** | 中 | 中 - 运营压力 | 1) 缓存优化减少推理量 2) 动态扩缩降低空闲成本 3) 模型蒸馏到更小规格 |
| **APK 体积过大** | 低 | 中 - 影响用户下载意愿 | 1) NDK so 按 ABI 分包 2) Vosk 模型按需下载 3) App Bundle 分发 |
| **Android 各厂商 IME 兼容性** | 高 | 中 - 部分设备功能异常 | 1) 主流机型真机测试矩阵 2) 降级方案兜底 3) 用户反馈快速修复通道 |

### 12.2 性能风险热力图

```
              影响程度
         低      中      高
      ┌───────┬───────┬───────┐
  高  │       │ 兼容性 │ ASR   │
概    │       │ 弱网   │ 准确率│
率    ├───────┼───────┼───────┤
  中  │       │ GPU成本│ LLM   │
      │       │ 缓存率 │ 延迟  │
      ├───────┼───────┼───────┤
  低  │       │ APK体积│       │
      │       │       │       │
      └───────┴───────┴───────┘

重点关注右上象限：ASR 准确率 + LLM 延迟
```

---

## 13. 总结

本架构方案以**性能为第一优先级**，核心思路：

1. **四级缓存金字塔**：将 65%+ 的请求在本地或 Redis 层消化，只有 ~35% 的请求真正需要 LLM 推理
2. **零阻塞主线程**：所有 AI/网络操作异步执行，键盘永远丝滑
3. **流式语音处理**：边录边传边识别，体感延迟最小化
4. **Native 性能热路径**：音频处理走 NDK，键盘渲染走 Canvas 直绘
5. **优雅降级**：离线有规则引擎兜底，超时有缓存兜底，永远不让用户卡死

**一句话总结**：用空间换时间，用复杂度换体验，让每一毫秒都对得起用户的等待。

---

*架构师A（性能狂人）- "慢就是犯罪"*
