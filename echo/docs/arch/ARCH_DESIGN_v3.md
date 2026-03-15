# 架构设计 v3 - 极速开发方案

**Sign-Input 听障智能输入法**

| 信息 | 内容 |
|------|------|
| 架构师 | C（极速开发派） |
| 版本 | v3.0 |
| 日期 | 2026-03-14 |
| 设计理念 | 复用为王、最小 MVP、快速验证 |

---

## 1. 核心设计理念

### 设计原则

| 原则 | 说明 |
|------|------|
| **复用优先** | 能用成熟开源库绝不自研，能调 API 绝不训模型 |
| **MVP 极简** | 只做验证核心价值的最小功能集，其余全部后置 |
| **云端优先** | 端侧只做 UI 和缓存，智能能力全部放云端，降低端侧复杂度 |
| **YAGNI** | You Ain't Gonna Need It —— 不做任何"将来可能需要"的过度设计 |
| **快速失败** | 2 周一个迭代，用数据验证假设，不行就 pivot |

### 一句话架构

> **基于 HeliBoard 开源键盘 Fork + 云端 LLM API 的"薄客户端"架构。**
> 
> 端侧复用成熟开源输入法框架处理键盘 UI 和基础输入；云端调用现成 LLM API（通义千问/GLM-4）做语序重构和语音增强；中间用一层轻量 Backend-for-Frontend（BFF）做 API 编排和用户数据管理。

---

## 2. 系统架构图

```
┌─────────────────────────────────────────────────────────┐
│                    Android 设备（端侧）                    │
│                                                         │
│  ┌───────────────────────────────────────────────────┐  │
│  │            Sign-Input IME Service                 │  │
│  │  (Fork from HeliBoard, Kotlin)                    │  │
│  │                                                   │  │
│  │  ┌─────────────┐ ┌──────────────┐ ┌───────────┐  │  │
│  │  │  26键键盘UI  │ │  预览栏组件   │ │ 模式切换   │  │  │
│  │  │  (复用)      │ │  (新增)      │ │ Toggle    │  │  │
│  │  └──────┬──────┘ └──────┬───────┘ └─────┬─────┘  │  │
│  │         │               │               │         │  │
│  │  ┌──────┴───────────────┴───────────────┴──────┐  │  │
│  │  │          InputController (核心控制器)         │  │  │
│  │  │  · composingText 管理                        │  │  │
│  │  │  · 模式状态机（普通/手语）                      │  │  │
│  │  │  · 语音输入触发（长按空格）                      │  │  │
│  │  └──────────────────┬──────────────────────────┘  │  │
│  │                     │                             │  │
│  │  ┌──────────────────┴──────────────────────────┐  │  │
│  │  │           CloudApiClient (网络层)             │  │  │
│  │  │  · Retrofit + OkHttp                        │  │  │
│  │  │  · 请求队列 & 超时重试                         │  │  │
│  │  │  · 离线降级策略                               │  │  │
│  │  └──────────────────┬──────────────────────────┘  │  │
│  │                     │                             │  │
│  │  ┌─────────────┐  ┌┴────────────┐                │  │
│  │  │ LocalCache  │  │ AuthManager │                │  │
│  │  │ (Room DB)   │  │ (授权管理)   │                │  │
│  │  └─────────────┘  └─────────────┘                │  │
│  └───────────────────────────────────────────────────┘  │
└────────────────────────┬────────────────────────────────┘
                         │ HTTPS
                         ▼
┌─────────────────────────────────────────────────────────┐
│                   BFF 层 (轻量后端)                       │
│                   Python FastAPI                         │
│                                                         │
│  ┌──────────────┐ ┌──────────────┐ ┌────────────────┐  │
│  │ /optimize    │ │ /speech      │ │ /user          │  │
│  │ 语序优化接口  │ │ 语音识别接口  │ │ 用户管理接口    │  │
│  └──────┬───────┘ └──────┬───────┘ └───────┬────────┘  │
│         │                │                  │           │
│  ┌──────┴────────────────┴──────────────────┴────────┐  │
│  │              API Orchestrator (编排层)              │  │
│  │  · Prompt 模板管理                                 │  │
│  │  · 多模型 Fallback                                │  │
│  │  · 请求日志 & A/B 测试                             │  │
│  └──────────────────┬───────────────────────────────┘  │
│                     │                                   │
│  ┌─────────────┐  ┌┴────────────┐  ┌────────────────┐  │
│  │ Redis       │  │ PostgreSQL  │  │ 对象存储(OSS)  │  │
│  │ (缓存/限流)  │  │ (用户数据)   │  │ (语音文件暂存) │  │
│  └─────────────┘  └─────────────┘  └────────────────┘  │
└──────────┬──────────────────┬───────────────────────────┘
           │                  │
           ▼                  ▼
┌──────────────────┐ ┌────────────────────┐
│  LLM API 服务     │ │  ASR API 服务       │
│                  │ │                    │
│  · 通义千问 API   │ │  · 讯飞语音 API     │
│  · GLM-4 (备选)  │ │  · 百度语音 (备选)   │
│  · OpenAI (备选)  │ │                    │
└──────────────────┘ └────────────────────┘
```

---

## 3. 关键技术选型

### 3.1 端侧技术栈

| 组件 | 选型 | 理由（开发效率） | 备选 |
|------|------|------------------|------|
| **IME 框架** | HeliBoard (Fork) | 成熟开源 Android 键盘，Kotlin 实现，已有完整 26 键布局、主题系统、InputMethodService 集成。Fork 后改造成本最低 | FlorisBoard |
| **开发语言** | Kotlin | Android 官方推荐，团队普遍熟悉 | - |
| **UI 框架** | Android Views (XML) | HeliBoard 已有完整 View 体系，沿用成本为零。预览栏用 ConstraintLayout 新增即可 | Compose（学习成本高，与 HeliBoard 现有代码不兼容） |
| **网络层** | Retrofit 2 + OkHttp 4 | 行业标准，代码生成接口，拦截器生态丰富 | Ktor Client |
| **本地存储** | Room + DataStore | Jetpack 官方方案，Room 做结构化数据，DataStore 做配置项 | - |
| **依赖注入** | Hilt | Jetpack 官方 DI，模板代码少 | Koin（更轻量但类型不安全） |
| **语音录制** | Android AudioRecord | 系统原生 API，零依赖 | - |
| **音频编码** | Opus (via libopus) | 低带宽高质量，适合语音上传 | AAC |

### 3.2 后端技术栈

| 组件 | 选型 | 理由（开发效率） | 备选 |
|------|------|------------------|------|
| **BFF 框架** | Python FastAPI | 异步高性能，自带 OpenAPI 文档，Python 生态便于快速对接各家 AI API | Go Gin |
| **数据库** | PostgreSQL | 通用关系型，Supabase 可免运维 | MySQL |
| **缓存** | Redis | Prompt 结果缓存 + 接口限流 | 内存缓存 |
| **部署** | Docker + 阿里云 ECS | 最快上线路径，单机即可支撑 MVP | K8s（过度设计） |
| **CI/CD** | GitHub Actions | 免费额度充足，与代码仓库无缝集成 | - |

### 3.3 AI 能力选型

| 能力 | 选型 | 理由 | 成本估算 |
|------|------|------|----------|
| **语序重构** | 通义千问 qwen-plus API | 国产中文理解最优之一；API 成熟稳定；价格合理（~0.004元/千token） | ~500元/月（10万次调用） |
| **语音识别** | 讯飞语音听写 API | 国内 ASR 市占率第一；SDK 成熟；支持自定义热词提高听障用户识别率 | ~300元/月（5万次调用） |
| **语音增强** | 通义千问 qwen-plus API（复用） | 将 ASR 粗糙结果 + 上下文通过 Prompt 增强修正，无需额外模型 | 已含在上方费用中 |
| **备选 LLM** | GLM-4 API / DeepSeek API | 多模型 Fallback 防止单点故障 | 按量计费 |

---

## 4. 复用资源清单

### 4.1 直接复用（零开发成本）

| 资源 | 来源 | 复用内容 | 许可证 |
|------|------|----------|--------|
| HeliBoard | GitHub 开源 | 26键键盘UI、InputMethodService、主题系统、词库管理、按键振动/声音反馈 | Apache 2.0 |
| Retrofit + OkHttp | Square 开源 | HTTP 客户端、拦截器、JSON 序列化 | Apache 2.0 |
| Room + DataStore | Google Jetpack | 本地数据库 ORM、KV 存储 | Apache 2.0 |
| FastAPI | Python 开源 | Web 框架、OpenAPI 文档自动生成 | MIT |

### 4.2 SDK 集成（低开发成本）

| SDK | 厂商 | 集成内容 | 预计集成工时 |
|-----|------|----------|------------|
| 讯飞语音听写 SDK | 科大讯飞 | 实时语音识别、音频流处理 | 2 天 |
| 通义千问 API | 阿里云 | Chat Completions 接口 | 1 天 |
| 阿里云 OSS SDK | 阿里云 | 语音文件暂存上传 | 0.5 天 |

### 4.3 需新增开发的模块

| 模块 | 说明 | 预计工时 |
|------|------|----------|
| 预览栏 UI 组件 | 键盘上方的优化前/后对比显示区 | 3 天 |
| Sign-Logic Toggle | 模式切换开关及状态管理 | 1 天 |
| InputController | 核心控制器：组合文本管理、模式路由 | 3 天 |
| BFF API 层 | 3 个核心接口 + Prompt 编排 | 4 天 |
| 授权与隐私模块 | 首次使用授权弹窗、数据使用说明 | 1 天 |

---

## 5. 模块划分

### 5.1 端侧模块结构

```
sign-input-app/
├── app/                          # 应用壳（设置页、首次引导）
├── ime-core/                     # IME 核心模块
│   ├── keyboard/                 # [复用] HeliBoard 键盘 UI
│   │   ├── KeyboardView.kt      # 26键键盘视图
│   │   ├── KeyboardLayout.xml   # 键盘布局定义
│   │   └── ThemeManager.kt      # 主题管理
│   ├── preview/                  # [新增] 预览栏模块
│   │   ├── PreviewBarView.kt    # 预览栏 UI
│   │   ├── DiffHighlighter.kt   # 差异高亮工具
│   │   └── PreviewViewModel.kt  # 预览状态管理
│   ├── controller/               # [新增] 核心控制器
│   │   ├── InputController.kt   # 输入控制核心
│   │   ├── ModeStateMachine.kt  # 普通/手语模式状态机
│   │   └── VoiceTrigger.kt      # 长按空格触发语音
│   └── service/                  # [改造] IME Service
│       └── SignInputService.kt  # 继承 InputMethodService
├── cloud-client/                 # 云端通信模块
│   ├── api/                      
│   │   ├── OptimizeApi.kt       # 语序优化接口
│   │   ├── SpeechApi.kt         # 语音识别接口
│   │   └── UserApi.kt           # 用户接口
│   ├── interceptor/              
│   │   ├── AuthInterceptor.kt   # 认证拦截器
│   │   └── RetryInterceptor.kt  # 重试拦截器
│   └── cache/                    
│       └── OptimizeCache.kt     # 优化结果缓存
├── voice/                        # 语音录制模块
│   ├── AudioRecorder.kt         # 音频录制
│   └── OpusEncoder.kt           # Opus 编码
├── data/                         # 数据层
│   ├── db/                       
│   │   ├── AppDatabase.kt       # Room 数据库
│   │   └── OptimizeHistory.kt   # 优化历史实体
│   └── prefs/                    
│       └── UserPreferences.kt   # DataStore 配置
└── auth/                         # 授权与隐私
    ├── ConsentManager.kt        # 用户授权管理
    └── PrivacyPolicy.kt         # 隐私政策展示
```

### 5.2 后端模块结构

```
sign-input-backend/
├── app/
│   ├── main.py                  # FastAPI 入口
│   ├── routers/
│   │   ├── optimize.py          # 语序优化路由
│   │   ├── speech.py            # 语音识别路由
│   │   └── user.py              # 用户管理路由
│   ├── services/
│   │   ├── llm_service.py       # LLM 调用封装（多模型支持）
│   │   ├── asr_service.py       # ASR 调用封装
│   │   └── prompt_manager.py    # Prompt 模板管理
│   ├── models/
│   │   ├── schemas.py           # Pydantic 数据模型
│   │   └── db_models.py         # SQLAlchemy ORM 模型
│   ├── middleware/
│   │   ├── auth.py              # JWT 认证中间件
│   │   ├── rate_limit.py        # 限流中间件
│   │   └── ab_test.py           # A/B 测试中间件
│   └── config.py                # 配置管理
├── prompts/                     # Prompt 模板（可热更新）
│   ├── sign_optimize_v1.txt     # 手语语序优化 Prompt
│   └── speech_enhance_v1.txt    # 语音结果增强 Prompt
├── tests/
├── Dockerfile
├── docker-compose.yml
└── requirements.txt
```

---

## 6. 开发计划

### 6.1 工时估算

| 模块 | 预估工时（人天） | 复用比例 | 风险等级 |
|------|----------------|----------|----------|
| HeliBoard Fork & 适配 | 3 | 90% | 低 |
| 预览栏 UI（PreviewBar） | 3 | 0% | 低 |
| Sign-Logic Toggle | 1 | 0% | 低 |
| InputController 核心控制器 | 3 | 20% | 中 |
| 语音录制 & 编码 | 2 | 70% | 低 |
| CloudApiClient 网络层 | 2 | 80% | 低 |
| BFF 后端（3个API） | 4 | 30% | 中 |
| Prompt 调优 & 测试 | 5 | 0% | **高** |
| 授权与隐私模块 | 1 | 50% | 低 |
| 联调 & 集成测试 | 3 | 0% | 中 |
| Bug 修复 & 打磨 | 3 | 0% | 中 |
| **合计** | **30 人天** | **平均 ~40%** | - |

### 6.2 里程碑

| 里程碑 | 周期 | 交付物 |
|--------|------|--------|
| M1: 键盘壳 | 第 1 周 | Fork HeliBoard，跑通 26键输入 + 模式切换 |
| M2: 语序优化 | 第 2-3 周 | 预览栏 + 云端语序优化 API 联通 |
| M3: 语音输入 | 第 4 周 | 长按空格触发语音 → ASR → LLM 增强 → 预览栏 |
| M4: MVP 打磨 | 第 5 周 | 授权流程、离线降级、性能优化、Bug 修复 |
| M5: 内测发布 | 第 6 周 | APK 签名打包、内测分发、数据埋点上线 |

**总周期：6 周（1名 Android 开发 + 1名后端开发 + 0.5名 PM）**

---

## 7. 最小功能集（MVP）

### 7.1 MVP 包含

| # | 功能 | 优先级 | 说明 |
|---|------|--------|------|
| 1 | 26 键中文键盘 | P0 | Fork HeliBoard，基础拼音输入 |
| 2 | 手语模式切换 | P0 | Toggle 开关，切换普通/手语模式 |
| 3 | 语序优化（点击触发） | P0 | 手语模式下点击"优化"按钮，云端 LLM 重构语序 |
| 4 | 预览栏（优化前/后） | P0 | 显示原文和优化结果，支持选择提交 |
| 5 | 模糊语音输入 | P0 | 长按空格触发，ASR + LLM 增强 |
| 6 | 用户授权流程 | P0 | 首次使用弹窗，云端处理授权 |

### 7.2 MVP 不包含（后续迭代）

| 功能 | 推迟理由 |
|------|----------|
| 个人习惯学习 | 需要足够数据积累，MVP 先收集 |
| 快捷短语库 | 锦上添花，不影响核心价值验证 |
| 优化历史记录 | P1 功能，第二版加入 |
| 9 宫格布局 | 需求已确认仅 26 键 |
| iOS 版本 | 已确认仅 Android MVP |
| 离线模式 | 复杂度过高，MVP 依赖云端 |

---

## 8. 快速迭代路径

### 第一版 MVP（6 周）
- 核心双功能：语序优化 + 模糊语音
- 最简 UI，功能可用即可
- 数据埋点体系上线，为后续迭代提供数据支撑

### 第二版增强（+3 周）
- 个人表达习惯学习（基于历史数据）
- 高频场景快捷短语库
- 优化历史记录 & 收藏
- UI 打磨 & 无障碍增强

### 第三版优化（+3 周）
- A/B 测试 Prompt 策略
- 性能优化（预加载、Prompt 缓存）
- 9 宫格键盘布局
- 社区短语共享（P2）

### 后续路线图
- iOS 版本（React Native 或 Swift 原生）
- 端侧小模型（离线基础优化）
- 双向沟通辅助模式

---

## 9. 接口定义

### 9.1 端侧 ↔ BFF 接口

#### 9.1.1 语序优化接口

```
POST /api/v1/optimize

Request:
{
  "text": "饭 吃 我 想",           // 用户输入的原始文本
  "mode": "sign_language",         // 模式：sign_language | normal
  "context": "和朋友聊约饭",       // 可选：当前对话上下文
  "user_id": "uuid-xxx"           // 用户标识（匿名ID）
}

Response:
{
  "original": "饭 吃 我 想",
  "optimized": "我想吃饭",
  "confidence": 0.95,              // 优化置信度
  "alternatives": [                // 可选：备选方案
    "我想去吃饭"
  ],
  "latency_ms": 320                // 处理耗时
}

错误码:
- 200: 成功
- 400: 输入文本为空或过长（>500字）
- 429: 请求频率超限
- 503: AI 服务暂时不可用（触发降级）
```

#### 9.1.2 语音识别接口

```
POST /api/v1/speech/recognize

Request: (multipart/form-data)
- audio_file: binary (Opus 编码，最长 30秒)
- user_id: string
- context: string (可选，当前输入上下文)

Response:
{
  "asr_raw": "我嗯想嗯去嗯那个超市",  // ASR 原始结果
  "enhanced": "我想去超市",            // LLM 增强后结果
  "confidence": 0.82,
  "latency_ms": 850
}

错误码:
- 200: 成功
- 400: 音频格式不支持或超时长
- 413: 文件过大（>2MB）
- 503: ASR 服务不可用
```

#### 9.1.3 用户管理接口

```
POST /api/v1/user/register
{
  "device_id": "android-xxx",
  "consent_granted": true,          // 用户已授权
  "consent_version": "v1.0"
}

Response:
{
  "user_id": "uuid-xxx",
  "token": "jwt-xxx",
  "expires_in": 2592000             // 30天
}
```

### 9.2 BFF ↔ LLM API 接口

#### Prompt 模板：语序优化

```
System Prompt:
你是一个专为听障人士设计的中文语序优化助手。
用户可能按照手语语法（SOV语序）或关键词堆叠方式输入。
你的任务是将输入重构为自然、流畅的标准中文。

规则：
1. 保留用户的所有关键信息，不增加无关内容
2. 可适度推断补充语气词（如"了"、"完"、"呢"）
3. 如果输入已是标准中文，直接返回原文
4. 返回格式：仅返回优化后的文本，不要解释

User Prompt:
请优化以下文本：{user_input}
上下文：{context}
```

#### Prompt 模板：语音增强

```
System Prompt:
你是一个语音识别结果修正助手。以下是对听障/言语障碍用户的语音识别结果。
识别结果可能包含：错字、多余的语气词（嗯、啊）、断句错误。
请修正为用户最可能想表达的自然中文。

规则：
1. 删除无意义的填充词（嗯、啊、那个）
2. 修正明显的同音字错误
3. 保持原意，不过度推断
4. 返回格式：仅返回修正后的文本

User Prompt:
ASR识别结果：{asr_result}
上下文：{context}
```

### 9.3 端侧内部关键接口

```kotlin
// 核心控制器接口
interface IInputController {
    fun onTextInput(text: String)           // 文本输入事件
    fun onOptimizeRequested()               // 用户点击"优化"
    fun onVoiceTriggered()                  // 长按空格触发语音
    fun onVoiceStopped()                    // 松开空格停止录音
    fun onModeChanged(mode: InputMode)      // 模式切换
    fun onOptimizeResultSelected(useOptimized: Boolean) // 用户选择结果
}

enum class InputMode {
    NORMAL,         // 普通输入模式
    SIGN_LANGUAGE   // 手语优化模式
}

// 预览栏状态
data class PreviewState(
    val original: String = "",
    val optimized: String = "",
    val isLoading: Boolean = false,
    val showPreview: Boolean = false,
    val confidence: Float = 0f
)

// 云端调用接口
interface CloudService {
    suspend fun optimizeText(request: OptimizeRequest): Result<OptimizeResponse>
    suspend fun recognizeSpeech(audio: ByteArray, context: String?): Result<SpeechResponse>
}
```

---

## 10. 已知权衡

### 10.1 为速度做出的牺牲

| 牺牲项 | 影响 | 缓解措施 | 偿还时机 |
|--------|------|----------|----------|
| **强依赖云端** | 无网络时功能不可用 | 显示友好提示"当前功能需联网"，基础键盘输入不受影响 | v2 引入端侧小模型 |
| **Fork 而非自研键盘** | 受上游代码质量影响，定制灵活度有限 | 选择代码质量高、维护活跃的 HeliBoard；仅 Fork 不 Follow upstream | 验证成功后考虑自研 |
| **单一云服务商** | 存在供应商锁定风险 | BFF 层抽象 LLM/ASR 接口，可随时切换 | v2 增加多供应商 |
| **不做离线** | MVP 阶段不支持离线使用 | 本地缓存最近 50 条优化结果，常用短语可离线命中 | v3 引入 ONNX Runtime 端侧推理 |
| **不做个性化** | 初期无法学习用户个人表达习惯 | 通过 Prompt 的 few-shot 注入高频场景示例 | v2 基于用户历史数据个性化 |
| **Python BFF** | 相比 Go/Java 性能略低 | MVP 阶段 QPS 极低，完全够用；FastAPI 异步框架性能优秀 | 流量增长后迁移或加机器 |

### 10.2 第三方依赖风险评估

| 依赖 | 风险 | 概率 | 影响 | 缓解策略 |
|------|------|------|------|----------|
| HeliBoard 开源项目 | 项目停止维护 | 低 | 中 | Fork 后独立维护，不依赖上游更新 |
| 通义千问 API | 服务中断/涨价 | 低 | 高 | BFF 层已抽象，可快速切换到 GLM-4 / DeepSeek |
| 讯飞语音 API | 服务中断/政策变更 | 低 | 高 | 预留百度语音 API 接口，1天内可切换 |
| 阿里云基础设施 | 区域性故障 | 极低 | 高 | MVP 可接受，后续做多可用区 |

### 10.3 性能预期（非极致，但够用）

| 指标 | 目标值 | 说明 |
|------|--------|------|
| 语序优化延迟 | < 1.5s（P95） | LLM API 调用 ~800ms + 网络 ~300ms + BFF ~200ms |
| 语音识别延迟 | < 3s（P95） | 音频上传 ~500ms + ASR ~1s + LLM增强 ~800ms |
| 键盘响应延迟 | < 50ms | 本地渲染，不受网络影响 |
| 冷启动时间 | < 800ms | IME Service 启动 |
| APK 体积 | < 25MB | HeliBoard 基座 ~15MB + 新增代码 ~5MB + SDK ~5MB |
| 内存占用 | < 80MB | 输入法常驻内存需控制 |

---

## 11. 技术债务清单

> 以下是为了快速上线而有意识接受的技术债务，需在后续版本中系统性偿还。

| # | 债务项 | 严重度 | 偿还计划 | 预计偿还版本 |
|---|--------|--------|----------|-------------|
| 1 | 无离线能力 | 中 | 引入端侧 ONNX 小模型做基础语序修正 | v3 |
| 2 | 无个性化学习 | 中 | 基于用户历史优化数据 fine-tune Prompt | v2 |
| 3 | 单点后端部署 | 中 | 迁移到容器编排（K8s）+ 多副本 | 用户量突破 1万 |
| 4 | 无端到端加密 | 低 | HTTPS 已有传输加密，后续加应用层加密 | v2 |
| 5 | Prompt 硬编码版本 | 低 | 建设 Prompt 版本管理 + A/B 实验平台 | v2 |
| 6 | 无自动化测试 | 中 | 补充 UI 测试（Espresso）+ API 测试 | v2 |
| 7 | HeliBoard 深度耦合 | 低 | 抽象键盘接口层，解耦上游依赖 | v3 |
| 8 | 监控告警缺失 | 中 | 接入 Grafana + Prometheus + Sentry | v2 |

---

## 12. A/B 测试策略

### 12.1 BFF 层内置实验框架

```
实验维度：
├── Prompt 版本（sign_optimize_v1 vs v2 vs v3）
├── LLM 模型（qwen-plus vs glm-4 vs deepseek）
├── ASR 服务（讯飞 vs 百度）
└── UI 交互（预览栏样式 A vs B）

实现方式：
- BFF 中间件根据 user_id hash 分流
- 实验配置存 Redis，支持热更新
- 每次请求记录实验组 + 结果指标
- 后台看板展示各组指标对比
```

### 12.2 关键实验

| 实验 | 假设 | 成功指标 |
|------|------|----------|
| Prompt 版本对比 | v2 Prompt 的语序优化满意度更高 | 用户选择优化结果的比例 ≥ 80% |
| 有/无 context | 传入上下文可提升优化准确度 | 优化结果采纳率对比 |
| 语音增强开/关 | LLM 增强后的语音识别结果更准确 | 用户修改次数减少 ≥ 30% |

---

## 13. 安全与隐私设计

### 13.1 最小化原则

```
[端侧]                    [BFF]                    [AI API]
   │                        │                         │
   │  用户输入文本            │                         │
   │ ─────────────────────> │  匿名化处理后转发          │
   │   (HTTPS + JWT)        │ ──────────────────────> │
   │                        │                         │
   │                        │  AI 返回结果              │
   │  优化结果               │ <────────────────────── │
   │ <───────────────────── │  日志中不存原始文本        │
   │                        │                         │
```

### 13.2 关键安全措施

| 措施 | 实现方式 | 优先级 |
|------|----------|--------|
| 传输加密 | 全链路 HTTPS (TLS 1.3) | P0 |
| 身份认证 | JWT Token（30天有效期） | P0 |
| 用户授权 | 首次使用弹窗，明确告知数据用途 | P0 |
| 接口限流 | Redis + 令牌桶算法，100次/分钟/用户 | P0 |
| 数据脱敏 | BFF 日志不记录原始输入文本 | P0 |
| 数据留存 | 语音文件处理后 24h 内自动删除 | P1 |

---

## 14. 部署架构（MVP）

```
                    ┌─────────────────┐
                    │   阿里云 ECS     │
                    │   2核4G          │
                    │                 │
                    │  ┌───────────┐  │
                    │  │ Nginx     │  │
   Android App ────>│  │ (反向代理) │  │
     (HTTPS)        │  └─────┬─────┘  │
                    │        │        │
                    │  ┌─────┴─────┐  │
                    │  │ FastAPI   │  │
                    │  │ (Uvicorn) │  │
                    │  └─────┬─────┘  │
                    │        │        │
                    │  ┌─────┴─────┐  │
                    │  │ Redis     │  │
                    │  │ PostgreSQL│  │
                    │  └───────────┘  │
                    └─────────────────┘
                    
    成本估算（MVP阶段）：
    · ECS 2核4G:   ~150元/月
    · LLM API:     ~500元/月
    · ASR API:     ~300元/月
    · OSS 存储:    ~20元/月
    · 域名+SSL:    ~100元/年
    ─────────────────────────
    总计:          ~970元/月 + 100元/年
```

---

## 总结

| 维度 | 本方案表现 |
|------|-----------|
| **开发速度** | 6 周 MVP 上线（2.5 人团队） |
| **复用率** | 端侧键盘 ~90% 复用 HeliBoard，AI 能力 100% 调用现成 API |
| **月度成本** | ~970元/月（MVP 阶段） |
| **核心风险** | Prompt 调优效果不确定（用 A/B 测试缓解） |
| **扩展路径** | 清晰的 v1→v2→v3 迭代计划，技术债务已明确标注 |

**底线承诺：6 周内交付可用 MVP APK，让真实听障用户开始试用，用数据驱动后续迭代。**
