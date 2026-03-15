## Echo fcitx5-Android 任务分类（按角色/能力拆分）

**版本**：v1.0  
**对应架构文档**：`Evolved_ARCH_fcitx5.md`  
**说明**：本文件按「任务类型 + 能力方向」进行分类，方便不同同学/AI 并行开发，最后由集成同学统一整合。

---

## 一、Android IME 内核 & fcitx5 集成类

**适合**：熟悉 NDK / JNI / Android 输入法框架的同学。

- **T-IME-1：fcitx5-Android 基线落地（F1）**
  - Fork 并编译 fcitx5-Android，打出可安装 APK。
  - 在 3–5 台主流机型上验证基础功能：中文/英文输入、应用切换、横竖屏等。

- **T-IME-2：提交路径拦截 + `SignInputManager` 接入（F2）**
  - 在 fcitx5 提交路径中封装：
    - `commitTextFromEngine(text: String)` → 调用 `signInputManager.onBeforeCommit(text)`。
  - Sign 模式下被拦截时不调用 `InputConnection.commitText`，仅进入预览流程。

- **T-IME-3：JNI & C++ 内核状态重置（F1/F2）**
  - 找到 fcitx5 C++ 层重置接口（如 `reset` / `clearPreedit` 等）。
  - 在 Android 侧封装 `FcitxNativeApi.resetState()`，通过 NativeTaskQueue 串行调用。
  - `SignInputManager` 在进入预览模式前显式调用 reset，保证 JNI/JVM 状态同步。

- **T-IME-4：按键扩展：长按空格 & Backspace 策略（F3）**
  - 在键盘事件中接入：
    - `onLongPressKey(KEYCODE_SPACE)` → `signInputManager.onLongPressSpace()`。
  - Backspace 行为：
    - PREVIEW 状态：退格只删除预览缓冲，不操作目标输入框。
    - IDLE 状态：退格放行给 fcitx5，按原逻辑删字。

---

## 二、Android UI / 交互 & 无障碍类

**适合**：熟悉 Android View/UI、交互设计、无障碍的同学。

- **T-UI-1：Sign 模式按钮 + 主题高亮（F1）**
  - 在工具栏新增「手语模式」按钮。
  - 与 `SignModeController` 对接：切换 NORMAL/SIGN，状态持久化到 SharedPreferences。
  - 根据模式切换键盘配色 / 图标，做到视觉可区分。

- **T-UI-2：`SignPreviewBarView` 组件 & 状态机（F2）**
  - 设计并实现预览栏 UI，嵌入键盘上方：
    - 提供：`showOriginal` / `showLoading` / `showOptimized` / `hide`。
    - 提供：`setOnConfirmListener` / `setOnCancelListener` / `setOnCandidateClickListener`。
  - 落地状态机：`HIDDEN → IDLE → LOADING → PREVIEW → IDLE`，IDLE 时为 `GONE` 不占高度。
  - 使用 WindowInsets 等手段，确保不会遮挡目标应用输入框。

- **T-UI-3：「长按预览栏查看更多候选」交互（F2/F3）**
  - 支持长按预览栏弹出 AI 排序后的更多候选句子列表。
  - 候选点击后回填到预览栏，用户确认后一次性 commit。

- **T-UI-4：无障碍 / TalkBack 适配（贯穿）**
  - 预览栏从隐藏/空闲变为 PREVIEW 时，通过无障碍 API 发出提示。
  - 为预览文本及「确认」「取消」按钮增加合理的 `contentDescription`，优化焦点顺序。

---

## 三、Android 网络 & 语音链路类

**适合**：熟悉 Retrofit / WebSocket / 音频处理的同学。

- **T-NET-1：`SignOptimizeClient` 封装 `/api/v1/optimize`（F2）**
  - 统一请求模型：
    - `text`：原文；
    - `mode`：`"sign_reorder"` 或 `"normal"`；
    - `context`：可选上下文（如当前 app 包名等）。
  - 统一响应模型：
    - `optimized`、`confidence`、`processing_time_ms`。
  - Kotlin 接口建议：
    - `suspend fun optimize(request: OptimizeRequest): Result<OptimizedText>`。
  - 处理 token 注入、超时、错误码，将错误统一封装为 `Result.Failure`。

- **T-NET-2：`AsrClient` WebSocket 封装 `/api/v1/asr`（F3）**
  - 建立/维护到 BFF `/asr` 的 WebSocket 连接。
  - 推送 PCM 16kHz 单声道音频帧，接收 partial/final 文本。
  - 提供接口：
    - `startSession(token: String, listener: AsrListener)`；
    - `sendAudioChunk(data: ByteArray)`；
    - `finish()`。

- **T-VOICE-1：`SignVoiceController` 录音→ASR→优化流水线（F3）**
  - 录音实现（`AudioRecord` 为主）：
    - `start(onFinalText: (String) -> Unit, onError: (Throwable) -> Unit)`；
    - `stop()`。
  - 内部串联：
    - 录音 → `AsrClient` → 拿到 final text → `SignOptimizeClient.optimize` → `SignInputManager` → `SignPreviewBarView`。

- **T-VOICE-2：录音权限与引导体验（F3）**
  - 首次开启 Sign 模式时，通过引导页预先申请 `RECORD_AUDIO` 权限。
  - 权限被拒绝时，长按空格只给非侵入式提示，不直接拉起系统权限框。

---

## 四、Android 缓存 & 会话一致性类

**适合**：对状态管理、性能和边界条件敏感的同学。

- **T-CACHE-1：`SignCacheManager` L1 内存缓存（F3）**
  - 使用 LRU（如 `LinkedHashMap`）实现：
    - `lookup(key: OptimizeKey): OptimizedText?`；
    - `save(key: OptimizeKey, value: OptimizedText)`；
    - `clear()`。
  - Key 设计：
    - `text + appPackage + mode`（后续可扩展更多 context）。
  - 控制缓存大小（如最多 100 条），长文本（超过阈值）不进缓存。
  - 在 IME Service 的 `onTrimMemory` 等回调中，接到低内存信号时主动清理缓存。

- **T-STATE-1：输入会话 token & 结果对齐（F2/F3）**
  - 在 `SignInputManager` 中维护 `InputToken` / 递增 `sequenceId`。
  - 每次发起 `/optimize` 或 `/asr` 请求时附带当前 token。
  - 结果返回时先校验 token，仅当仍与当前会话一致时才应用到预览栏，否则丢弃。

---

## 五、后端 / BFF & 安全类

**适合**：后端 Kotlin / 安全方向的同学。

- **T-BFF-1：确认与维护 `/api/v1/optimize` 接口契约（F2）**
  - 保持与 `Evolved_ARCH_v1.2` 一致：
    - `POST /api/v1/optimize`；
    - 请求：`{ "text", "mode", "context" }`；
    - 响应：`{ "optimized", "confidence", "processing_time_ms" }`。
  - 增加对客户端 context 的可选支持（如 app 包名、上文摘要等）。
  - 输出联调文档：示例请求、错误码说明、测试环境地址。

- **T-BFF-2：`/api/v1/asr` WebSocket 接口对齐（F3）**
  - 确认：
    - 上行音频帧格式（编码、采样率、帧长等）；
    - 下行 partial/final 文本消息结构。
  - 提供简单的命令行/脚本测试工具，便于 IME 同学自测。

- **T-SEC-1：fcitx5 日志 / 埋点安全审计（F1/F2）**
  - 审查 fcitx5-Android fork 中是否存在把用户输入上报至第三方服务的逻辑。
  - 确保所有与 Sign-Input 相关的数据仅发往自家 Echo BFF，满足 TLS1.3 + 字段级加密等安全要求。

---

## 六、测试 / QA / 性能验证类

**适合**：QA、兼容性与性能测试方向的同学。

- **T-QA-1：功能回归与模式切换测试（F2/F3）**
  - NORMAL / SIGN 模式切换正确，状态持久。
  - Sign 模式下，所有文本先进入预览栏，用户确认后才 commit 至目标应用。
  - 取消操作、Backspace 行为符合预期。

- **T-QA-2：语音链路专项测试（F3）**
  - 长按空格 → 录音 → 识别 → 优化 → 预览 全链路验证。
  - 权限被拒绝、网络异常、ASR 超时等异常场景验证。

- **T-PERF-1：性能 & 内存压力测试（F2/F3）**
  - 多轮长文本优化、频繁语音输入场景下，观察 IME 进程内存和 CPU。
  - 验证 L1 缓存策略不会导致键盘频繁被系统回收（LMK）。

---

## 七、文档 & 集成收尾类

**适合**：架构 Owner、产品技术负责人或倾向文档/整合的同学。

- **T-DOC-1：客户端接口规范整理**
  - 将 `Evolved_ARCH_fcitx5.md` 中的模块接口（`SignModeController`、`SignInputManager`、`SignPreviewBarView`、`SignOptimizeClient` 等）汇总到一份统一的「客户端接口规范」文档（可在本仓 docs 目录中补充）。

- **T-INTEG-1：全链路集成走查 & 联调**
  - 在各模块开发完成后，组织一次从「按键输入」到「BFF 优化/ASR」再回到预览栏/输入框的全链路联调。
  - 对照 `Evolved_ARCH_fcitx5.md` 检查所有关键路径是否已经实现，记录剩余风险与后续迭代点。

