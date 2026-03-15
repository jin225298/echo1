# 演化版架构设计（fcitx5-Android 方案）

**文档版本**：v1.0  
**日期**：2026-03-15  
**整合者**：synthesizer（基于 Echo 架构二次演化）  
**状态**：用于 Echo（Sign-Input）基于 fcitx5-Android 的新实现方案

> 本版是在 `Evolved_ARCH_v1.2.md`（HeliBoard 方案）的基础上，针对「客户端 IME 底座从 HeliBoard 切换到 fcitx5-Android」的重新演化版本。  
> BFF / 后端 / AI / 安全设计大体沿用 Echo 架构，仅对客户端部分进行重构。

---

## 1. 设计目标与原则

### 1.1 设计目标

- **端侧目标**：在 Android 上基于 **fcitx5-Android** 实现一个稳定、中文支持完善的输入法底座；
- **功能目标**：在 fcitx5-Android 之上叠加 **Sign-Input 的专用能力**：
  - 手语语序优化模式（Sign Mode）；
  - 优化预览栏（原文/优化后对比）；
  - 长按空格触发的模糊发音语音输入。
- **后端目标**：最大复用 Echo 已有的 BFF / AI / 安全架构：
  - Ktor BFF，`/api/v1/optimize` + `/api/v1/asr`；
  - 通义千问（语序优化）、讯飞 WebSocket（ASR）；
  - 字段级加密 + 伪匿名化 + SQLCipher 分级加密等安全措施。

### 1.2 设计原则

1. **不重复造轮子**：IME 底座使用 fcitx5-Android，避免重写中文输入引擎。
2. **分层清晰**：fcitx5 负责「按键→文字」；Sign-Input 负责「文字→优化文字」。
3. **最小侵入**：对 fcitx5 的改动尽量收敛在少量挂接点，不大规模重写其内部逻辑。
4. **兼容 Echo BFF 架构**：保持与 `Evolved_ARCH_v1.2` 的接口和安全标准一致，避免重新设计后端。

---

## 2. 总体架构

### 2.1 系统架构图（高层）

```text
┌───────────────────────────────────────────────────────────────────────┐
│                         Cloud / Echo BFF (Ktor)                      │
│                                                                       │
│   /api/v1/optimize         /api/v1/asr (WebSocket/HTTP)   /api/v1/user│
│   语序优化 HTTP             模糊发音 ASR                 用户管理      │
│         │                           │                         │       │
│         ▼                           ▼                         ▼       │
│   通义千问 API                 本地 Vosk ASR 服务           PostgreSQL │
│   (文本优化)                   (echo/vosk-model-small-      Redis 缓存 │
│   + Redis/L1-L3 缓存            cn-0.22 中文模型)           SQLCipher  │
│                                  + 安全/监控                           │
└───────────────▲───────────────────────────────────────────────────────┘
                │ HTTPS + TLS1.3 + 证书固定（限时宽松）                     
┌───────────────┴───────────────────────────────────────────────────────┐
│                         Android Device (Sign-Input)                   │
│                                                                       │
│  ┌─────────────────────────────────────────────────────────────────┐  │
│  │                  fcitx5-Android IME Service                    │  │
│  │                                                                 │  │
│  │  ┌───────────────────────────────────────────────────────────┐  │  │
│  │  │    fcitx5 核心 (未改动或小改动)                            │  │  │
│  │  │  - 键盘布局/候选栏                                        │  │  │
│  │  │  - 拼音/英文输入引擎                                      │  │  │
│  │  │  - InputConnection/兼容性                                │  │  │
│  │  └───────────────────────────────────────────────────────────┘  │  │
│  │                   ▲                                  ▲          │  │
│  │                   │按键/文本                        │commitText │  │
│  │  ┌────────────────┴────────────────────────────────┴─────────┐  │  │
│  │  │                   Sign-Input 扩展层                      │  │  │
│  │  │                                                          │  │  │
│  │  │  - SignModeController     （普通/手语模式切换）          │  │  │
│  │  │  - SignPreviewBarView     （原文/优化后预览栏）          │  │  │
│  │  │  - SignInputManager       （拦截提交/协调优化/ASR）      │  │  │
│  │  │  - SignOptimizeClient     （调用 /optimize）             │  │  │
│  │  │  - SignVoiceController    （长按空格→录音→/asr）        │  │  │
│  │  │  - SignCacheManager       （L1 内存 + 简化 L2 缓存）     │  │  │
│  │  └──────────────────────────────────────────────────────────┘  │  │
│  └─────────────────────────────────────────────────────────────────┘  │
└───────────────────────────────────────────────────────────────────────┘
```

---

## 3. 客户端架构（fcitx5-Android + Sign-Input）

### 3.1 模块划分

在 fcitx5-Android 的工程中，新增 `signinput` 包：

- `signinput/SignMode.kt`
  - `enum class SignMode { NORMAL, SIGN }`
  - 通过工具栏按钮切换，并同步到 SharedPreferences（下次默认恢复上次模式）。

- `signinput/SignModeController`
  - 负责：
    - 提供 `toggleMode()` / `currentMode()`；
    - 告知 UI 当前模式（普通 / 手语）；
    - 驱动键盘高亮 / 颜色主题切换（满足「视觉区分模式」的需求）。

- `signinput/ui/SignPreviewBarView`
  - 嵌入到 fcitx5-Android 的键盘上方（布局文件或 Compose）；
  - 提供 API：
    - `showOriginal(text: String)`；
    - `showOptimized(original: String, optimized: String)`；
    - `setOnConfirmListener { ... }`；
    - `setOnCancelListener { ... }`。
  - 状态机（简化版）：
    - `HIDDEN → IDLE → LOADING → PREVIEW → IDLE`。
  - 推荐布局形态（示意）：

    ```text
    ┌───────────────────────────────────────────────┐
    │  预览栏  🖐️     │  ← SignPreviewBarView
    ├───────────────────────────────────────────────┤
    │  [候选词栏 / 工具栏 / 拼音候选]                │  ← fcitx5 原有候选区
    ├───────────────────────────────────────────────┤
    │  [主键盘区：26 键等]                           │
    └───────────────────────────────────────────────┘
    ```

    - 所有用户输入（键盘/语音）**先进入预览栏**，而不是直接进入聊天框；
    - 只有用户点击「🖐️」按钮时，才通过 `InputConnection.commitText()` 真正把文本提交到目标输入框；
    - 点击「取消」则清空当前预览内容，不向目标输入框提交任何文字。
    - 同时用户也可以长按预览栏来获取更多的ai排序优化之后的候选句子

- `signinput/SignInputManager`
  - IME 扩展层的核心协调者：
  - 对 fcitx5 暴露两个关键入口：
    - `fun onBeforeCommit(text: String): Boolean`
      - 在 fcitx5 准备 `commitText` 前调用；
      - 若 `mode == SIGN` 且 `text` 满足优化条件（长度、是否包含中文等）：
        - 拦截本次提交，触发优化流程；
        - 返回 `true`（IME 不直接 commit）。
      - 否则返回 `false`，IME 正常 `commitText(text)`。
    - `fun onLongPressSpace()`
      - 由空格键长按事件调用，启动语音输入流程。
  - 内部协调：
    - 调用 `SignCacheManager` 查缓存；
    - 未命中时调用 `SignOptimizeClient`；
    - 控制 `SignPreviewBarView` 的显示/隐藏和确认回调；
    - 在用户确认后最终调用 `InputConnection.commitText()`.

- `signinput/net/SignOptimizeClient`
  - 封装对 Echo BFF `/api/v1/optimize` 的 HTTP 调用（OkHttp/Retrofit + 协程）；
  - 处理：
    - JWT/Token 注入；
    - 超时/重试/错误码；
    - 对外统一返回 `Result<OptimizedText>`。

- `signinput/voice/SignVoiceController`
  - 负责「长按空格 → 录音 → 发送到 `/asr` → 得到文本」：
  - 内部流程：
    1. 请求并检查 `RECORD_AUDIO` 权限；
    2. 使用 `AudioRecord` 或系统 `SpeechRecognizer` 录音；
    3. 建立到 Echo BFF `/api/v1/asr` 的 WebSocket 连接；
    4. 推送音频帧，接收 partial/final 文本；
    5. 最终文本交给 `SignOptimizeClient` 做语序优化；
    6. 把结果通过 `SignInputManager` 回填到 `SignPreviewBarView`。

- `signinput/cache/SignCacheManager`
  - 简化版缓存实现：
    - **L1 内存**：`LinkedHashMap` LRU，缓存最近 N 条「原文 → 优化文」；
    - **L2 本地存储（可选，后期做）**：Room/SQLite，保存高频语序；
  - 对外：
    - `suspend fun lookup(text: String): OptimizedText?`
    - `suspend fun save(text: String, optimized: String)`

### 3.2 与 fcitx5 的整合点

#### 3.2.1 提交前拦截

在 fcitx5 准备执行 `InputConnection.commitText()` 的逻辑处，插入：

```kotlin
fun commitTextFromEngine(text: String) {
    if (signInputManager.onBeforeCommit(text)) {
        // 已被 Sign 模式拦截，不直接 commit
        return
    }
    inputConnection.commitText(text, 1)
}
```

这样：

- **NORMAL 模式**：`onBeforeCommit()` 返回 `false`，原逻辑不受影响；
- **SIGN 模式**：在「用户点击发送」或其它触发时，`onBeforeCommit()` 会将文本交给 `/optimize`，并通过预览栏让用户确认。

#### 3.2.2 长按空格语音输入

在 fcitx5 键盘按键事件处理里：

```kotlin
fun onLongPressKey(keyCode: Int) {
    if (keyCode == KEYCODE_SPACE) {
        signInputManager.onLongPressSpace()
        return
    }
    // 其他长按行为...
}
```

`SignInputManager.onLongPressSpace()` 内部会调用 `SignVoiceController.start()`，展示录音状态，结束后将识别+优化结果送入预览栏。

#### 3.2.3 模式切换 UI

- 在 fcitx5 的工具栏或设置中新增一个「手语模式」按钮：
  - 点击切换 `SignMode`；
  - 更新键盘配色/图标表示当前状态（满足文档中「颜色/主题区分模式」的需求）；
  - 将状态存入 SharedPreferences。  

---

## 4. 服务端与安全设计（沿用 Echo 架构）

> 本节大部分内容直接沿用 `Evolved_ARCH_v1.2.md` 中的设计，这里只强调与 fcitx5 方案相关的部分。

### 4.1 接口保持不变

- 语序优化：
  - `POST /api/v1/optimize`
  - 请求：`{ "text": "...", "mode": "sign_reorder" | "normal", "context": "..." }`
  - 响应：`{ "optimized": "...", "confidence": 0.9, "processing_time_ms": 850 }`
- 语音识别：
  - `WebSocket /api/v1/asr`（wss://）
  - 语音帧：PCM 16kHz 单声道；
  - 支持 partial/final 文本返回；
  - Token 过期 / 异常通过 WebSocket close code 处理（见 v1.2）。

### 4.2 安全与隐私

保持以下关键措施不变：

- TLS1.3 + 证书固定（限时宽松模式）；
- 客户端 SQLCipher 分级加密；
- 服务端字段级加密（AES-256-GCM）+ 伪匿名化用户标识；
- `OptimizeRecord` 不再存储 `mode` 明文，仅在聚合表里保留统计；
- 数据过期清理策略（OptimizeRecord 30 天，AuditLog 90 天）。

**新增注意点（与 fcitx5 整合相关）**：

- fcitx5 自身可能有日志/埋点机制，fork 时需确保：
  - 不向第三方服务发送用户输入内容；
  - 所有与 Sign-Input 相关的数据只发往 Echo BFF。

---

## 5. 实施路径（客户端侧）

> 后端/BFF 按 `Evolved_ARCH_v1.2` 的 M1/M2/M3 执行，本节只列出「从 Heliboard 切到 fcitx5」的客户端实施路径。

### 阶段 F1：fcitx5-Android Fork & 基础集成（约 1 周）

- Fork fcitx5-Android 仓库，编译通过；
- 在 3–5 台主流机型上验证其作为 IME 的基本可用性（显示键盘、输入中文、切应用等）；
- 加入 `SignMode` 与简单的模式切换按钮（仅改变 UI 状态，不影响输入）。

### 阶段 F2：手语模式 + 预览栏 + `/optimize` 集成（约 1–1.5 周）

- 在 fcitx5 的提交路径上接入 `SignInputManager.onBeforeCommit()`；
- 实现 `SignPreviewBarView` 并嵌入键盘上方；
- 接入 Echo BFF `/api/v1/optimize`：
  - 支持 `mode = sign_reorder`；
  - 实现基本超时/错误提示；
  - 暂时不做本地缓存。

### 阶段 F3：长按空格语音输入 + 简化缓存（约 1–1.5 周）

- 实现 `SignVoiceController`：
  - 长按空格启动录音；
  - 通过 BFF `/asr` WebSocket 发送音频并接收文本；
  - 将结果送入 `SignInputManager` 走同样的优化/预览流程。
- 实现 `SignCacheManager` 的 L1 内存缓存：
  - 缓存最近 N 条原文→优化结果，提升常用句响应速度；
  - 后续再考虑接入本地 Room/Redis（可作为 P1 迭代）。

---

## 6. 风险与缓解（fcitx5 相关）

| 风险 | 概率 | 影响 | 缓解措施 |
|------|------|------|---------|
| fcitx5-Android 代码复杂，学习成本高 | 中 | 中 | 优先只理解 IME 提交/按键/候选相关模块，其他保持不动 |
| 与 fcitx5 未来 upstream 更新冲突 | 中 | 中 | 以固定版本为基线，后续如需升级再单独评估 merge 成本 |
| 长按空格与 fcitx5 原有手势冲突 | 中 | 低 | 梳理 fcitx5 现有长按行为，如有冲突可换为「独立语音按钮」 |
| 录音权限交互复杂 | 中 | 中 | 复用 Echo Evolved_ARCH 中的「透明 Activity 权限请求 + 友好引导」方案 |
| 预览栏 UI 与 TalkBack 的兼容问题 | 中 | 中 | 按 v1.2 中 TalkBack 设计执行，确保预览栏节点有合理的无障碍描述 |

### 6.1 深层隐患与对策（JNI / IME 行为）

> 本小节补充来自 Android 底层实现、JNI 通讯和 UX 交互角度的潜在问题与解决思路。

1. **JNI 层与 JVM 层状态不同步**
   - 问题：fcitx5 核心在 C++ 层维护自己的 preedit/状态机，而 `SignInputManager` 在 Kotlin 层拦截提交；如果只在 JVM 层拦截 `commitText`，但不通知 C++ 内核，可能导致内核仍认为有未提交的预编辑内容。
   - 对策：
     - 在决定拦截（进入预览流程）时，除了不调用 `InputConnection.commitText`，还需要调用 fcitx5 暴露的「清空 preedit/重置状态」接口（例如 `reset()` / `clearPreedit()` 等，需要在 fcitx5-Android 封装为 Kotlin API）；
     - 视 fcitx5 的具体实现，在 `SignInputManager` 内约定：每次进入预览模式前先显式重置 fcitx5 的内部输入状态。

2. **预览栏高度与 WindowInsets 适配**
   - 问题：预览栏插在键盘上方会改变 IME 总高度，可能在浮动键盘/横屏场景下遮挡应用输入框。
   - 对策：
     - 预览栏在 `IDLE` 状态必须是 `GONE`，不占布局高度，只在 `LOADING`/`PREVIEW` 时短暂占位；
     - 使用 `WindowInsets` / `ViewTreeObserver` 监控键盘高度变化，确保预览栏不会超出可见区域；
     - 在横屏和“浮动键盘”模式下做专项 POC，必要时在这些模式减小预览栏高度或只显示单行摘要。

3. **InputConnection 行为差异（某些 App 自动发送）**
   - 问题：部分聊天类 App 收到 `commitText()` 后可能立即触发“发送”，如果输入期间已经有一次 commit，再在预览确认时 commit 一次，可能造成误发。
   - 对策：
     - 在 Sign 模式下，约定「**输入期间不向目标框 commit**，仅在用户点击预览栏的『确认』时执行一次唯一的 `commitText`」；
     - 不在普通按键输入阶段调用 `commitText`，而是只更新 IME 内部 composing/preedit；
     - 如发现个别 App 仍有自动发送行为，可基于包名白名单，为这些 App 在确认时增加兼容策略（例如只插入文本不加换行，或提示用户再按一次发送）。

4. **空格长按与语音输入的冲突与反馈**
   - 问题：fcitx5 可能已为空格长按绑定了「切换输入法」或「语言选择器」等行为，与 Sign-Input 的语音触发逻辑冲突。
   - 对策：
     - 在键盘事件处理处，显式设定优先级：当 `SignMode == SIGN` 时，空格长按优先交由 `SignVoiceController` 处理；否则回退到 fcitx5 默认行为；
     - 在开始录音时增加 Haptic Feedback（震动）+ 视觉状态（图标变为麦克风、预览栏显示“正在录音...”），结束录音时同样给出反馈，让用户在盲打场景中能感知录音状态。

5. **缓存一致性与上下文敏感性**
   - 问题：单纯以 `原文字符串 → 优化结果` 作为缓存 Key，可能忽略语境差异（同一句手语式文本在不同对话场景下最佳优化不同）。
   - 对策：
     - 在 L1 缓存的 Key 中引入轻量级上下文信息，例如：`hash(text + appPackageName)`，将当前 App 视为一个语境维度；
     - 后续如有需要，可在不增加太多复杂度的前提下，引入「上一条提交的短摘要」或「当前模式」作为附加特征，以提升缓存命中后结果的适配度。

6. **IME 进程内存“天花板”与缓存大小**
   - 问题：fcitx5 的 C++ 内核本身占用一定内存，再加上 JVM 层的 Kotlin 运行时和 L1 缓存，容易逼近系统对 IME 进程的内存限制；在长语音文本或频繁优化场景下，可能触发 LMK，表现为键盘闪退重启。
   - 对策：
     - 在 `SignCacheManager` 中为 L1 缓存设定**严格的 entry 上限**（例如 100 条）并使用 LRU 策略，控制总内存占用；
     - 监听 IME/Service 的 `onTrimMemory()` 回调，在收到 `TRIM_MEMORY_RUNNING_LOW` 等信号时主动清理缓存；
     - 对长文本（超过一定长度）的优化结果可以选择**不进入 L1 缓存**，只走一次性请求。

7. **权限请求的时机（非即时性问题）**
   - 问题：如果在用户长按空格触发录音时才弹出 RECORD_AUDIO 权限对话框，会严重打断输入流，用户可能误以为长按失败。
   - 对策：
     - 在 Sign 模式首次开启的引导流程中，通过「透明 Activity + 权限说明页」**提前请求录音权限**，而不是把权限请求延迟到长按空格那一刻；
     - 在权限被拒绝时，给出清晰的提示，并在长按空格时只显示“请先开启录音权限”的非侵入式提示，而不直接尝试录音。

8. **InputConnection 重启（Restart Input）与异步结果错配**
   - 问题：当用户在不同 App 间切换时，系统会触发 `onStartInput` / `restartInput`，如果某次 `/optimize` 或 `/asr` 请求尚在进行中，而用户已经切换了应用，晚到的结果可能被错误地填入新的输入环境。
   - 对策：
     - 为每次输入会话分配一个 `InputToken` 或递增 `sequenceId`，保存在 `SignInputManager` 中；
     - 发起 `/optimize` 或 `/asr` 请求时，将当前 token 附带在本地回调上下文里；
     - 结果返回时先对比 token：只有在 token 仍与当前输入会话一致时，才将结果应用到预览栏；否则直接丢弃，避免把 A 应用的结果填到 B 应用里。

9. **预览栏的无障碍可感知性**
   - 问题：开启 TalkBack 或其他无障碍服务的用户，如果预览栏弹出及内容更新没有发出可访问性事件，就无法感知到“文字已被拦截到预览栏而未提交”，影响使用理解。
   - 对策：
     - 在 `SignPreviewBarView` 的 `showOriginal` / `showOptimized` 中，当状态从 `HIDDEN/IDLE` 变为 `PREVIEW` 时，调用 `announceForAccessibility("优化结果已就绪，可滑动到预览栏查看")` 或等效的 Accessibility API；
     - 确保预览栏内的「确认」「取消」按钮和文本有合适的 `contentDescription`，并在焦点顺序中合理排列，方便 TalkBack 用户操作。

10. **Native 崩溃的“寂静回声”（C++ Crash Isolation）**
    - 问题：fcitx5 核心为 C++ 实现。若在 Kotlin 层通过 JNI 调用 `clearPreedit()` / `reset()` 时，因多线程竞争（如用户快速切换模式）导致 C++ 侧状态异常，可能引发整个 IME 进程 Segmentation Fault，表现为键盘瞬间消失且难以复现。
    - 对策：
      - 在 F1 阶段实现 JNI 封装时，**所有对 Native 的调用都必须在 fcitx5 的主逻辑线程（通常为 Native 事件循环线程）中串行执行**，避免在 Kotlin 协程或其他线程中直接跨线程操作 C++ 对象；
      - 引入一个 **NativeTaskQueue**（或等效的“投递到 Native 线程再执行”的桥接层），Kotlin 层只负责投递任务，由 Native 侧在同一线程内按序执行 `reset` / `clearPreedit` 等操作，从而消除竞态。

11. **“快速回删”的逻辑边界（The Backspace Trap）**
    - 问题：在 Sign 模式下，退格键（Backspace）若未明确定义行为，会出现：用户以为在删预览栏里的字，实际删的是已 commit 到输入框的内容；或反过来，在预览模式下按退格毫无反应。
    - 对策：
      - **PREVIEW 状态**：退格键由 Sign 层拦截，**仅删除预览栏缓冲区（SignBuffer）中的文本**，不向 `InputConnection` 发送删除；若缓冲区已空，可再考虑将退格“放行”给 fcitx5 或忽略；
      - **IDLE 状态**：退格键**放行给 fcitx5**，按原有逻辑删除目标 App 输入框中的内容；
      - 在 `SignInputManager` 或按键分发处显式实现上述状态分支，并在设计文档/注释中写清，避免后续维护时误改。

---

## 7. 已知权衡

| 权衡项 | 选择 | 理由 |
|--------|------|------|
| IME 底座 | fcitx5-Android | 中文能力强，社区成熟，自研成本最低 |
| 本地缓存深度 | MVP 阶段仅实现 L1 内存缓存 | 先保证链路跑通，再逐步增加 L2/L3 |
| UI 技术栈 | 继续使用 fcitx5 原有 View 体系，预览栏可先用 XML | 减少 Compose 混用带来的兼容性风险 |
| 语音实现方式 | BFF WebSocket + 讯飞 API | Echo 后端已具备，避免在 IME 直接集成厂商 SDK |

---

## 8. 总结

本架构将 **Echo 现有的 BFF + AI + 安全设计** 与 **fcitx5-Android 的成熟 IME 能力** 结合起来，在保证工程可行性和开发效率的前提下，为听障用户提供：

- 手语语序模式下的智能语序优化；
- 直观清晰的优化预览栏（原文/优化后对比）；
- 长按空格触发的模糊发音语音输入。

后续所有前端实现与任务拆分，建议以本文件为依据，由 `senior-developer` 按 `.qoder/architecture-workflow` 中的第六阶段流程进行任务分发与预演。 

