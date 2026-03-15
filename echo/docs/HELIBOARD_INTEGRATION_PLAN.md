# HeliBoard 集成方案 — Sign-Input 输入法

> 文档版本：v1.0  
> 日期：2026-03-15  
> 状态：已完成分析，待开发评审

---

## 1. HeliBoard 项目结构分析

### 1.1 仓库概览

```
heliboard/
├── app/
│   ├── build.gradle.kts          # 构建配置（compileSdk=35, minSdk=21）
│   └── src/main/
│       ├── java/helium314/keyboard/
│       │   ├── keyboard/          # 键盘视图层
│       │   ├── latin/             # IME 核心层
│       │   ├── event/             # 事件系统
│       │   ├── accessibility/     # 无障碍支持
│       │   └── settings/          # 设置 UI（Compose）
│       ├── res/layout/            # 布局文件
│       └── assets/
│           ├── layouts/           # 键盘 JSON 布局文件
│           └── dicts/             # 词典文件
├── gradle/
└── tools/
```

### 1.2 核心模块分析

#### 1.2.1 IME 服务入口 — `LatinIME.java`
- **位置**：`latin/LatinIME.java`（1842 行）
- **职责**：输入法服务主入口，继承 `InputMethodService`
- **关键方法**：
  - `onStartInputView()` — 键盘显示时触发
  - `onEvent()` — 处理所有按键事件（含 `VOICE_INPUT` 分支）
  - `onTextInput()` — 处理字符串输入
  - `updateSuggestionStripView()` — 更新候选词条
- **Voice 现状**：收到 `VOICE_INPUT` 事件时调用 `mRichImm.switchToShortcutIme(this)` 跳转其他输入法，**未实现原生语音识别**

#### 1.2.2 输入逻辑层 — `InputLogic.java`
- **位置**：`latin/inputlogic/InputLogic.java`
- **职责**：处理所有按键逻辑（删除、空格、提交词等）
- **关键方法**：
  - `onCodeInput()` — 单键输入入口
  - `onTextInput()` — 字符串输入入口
  - `commitText()` — 提交文字到目标 App

#### 1.2.3 键盘视图层 — `MainKeyboardView.java`
- **位置**：`keyboard/MainKeyboardView.java`
- **职责**：键盘渲染、触摸事件分发
- **事件链**：`PointerTracker → onLongPressKey(keyCode) → LatinIME`
- **长按机制**：`PointerTracker.onLongPressed()` 触发 `sListener.onLongPressKey(key.getCode())`

#### 1.2.4 模式切换 — `KeyboardSwitcher.java`
- **位置**：`keyboard/KeyboardSwitcher.java`
- **支持的模式**：`ELEMENT_ALPHABET`, `ELEMENT_SYMBOLS`, `ELEMENT_NUMPAD`, `ELEMENT_EMOJI` 等
- **扩展点**：可新增 `ELEMENT_SIGN` 模式或通过覆盖 Flag 标记当前 Sign 状态

#### 1.2.5 候选词条栏 — `SuggestionStripView.kt`
- **位置**：`latin/suggestions/SuggestionStripView.kt`（555 行）
- **职责**：显示候选词、工具栏按钮（Voice、Clipboard、Undo 等）
- **扩展点**：`ToolbarKey` 枚举可新增 `SIGN_MODE` 按钮

#### 1.2.6 布局结构

```
InputView (FrameLayout)
└── main_keyboard_frame (LinearLayout)
    ├── strip_container             ← 候选词 / 工具栏
    │   ├── SuggestionStripView     ← 候选词区域
    │   ├── emoji_tab_strip
    │   └── clipboard_strip
    └── KeyboardWrapperView
        ├── MainKeyboardView        ← 键盘主体
        ├── emoji_palettes_view
        └── clipboard_history_view
```

#### 1.2.7 数据库 — `Database.kt`
- **框架**：Room
- **现有 DAO**：`ClipboardDao.kt`（剪切板历史）
- **扩展点**：新增 `SignInputCacheDao` 表用于 L2 缓存

#### 1.2.8 设置系统 — `Settings.java` / `Settings.kt`
- **SharedPreferences 管理**：`SettingsValues.java` 读取所有配置
- **扩展点**：新增 `PREF_SIGN_INPUT_ENABLED`、`PREF_SIGN_INPUT_API_URL` 等 Key

#### 1.2.9 技术栈总结
| 类别 | 技术 |
|------|------|
| 语言 | Java + Kotlin（混合，新代码 Kotlin 优先） |
| UI | Android View + Jetpack Compose（Settings 界面） |
| 数据库 | Room SQLite |
| 序列化 | kotlinx-serialization-json |
| 网络 | **未引入**（需新增 OkHttp/Ktor） |
| 最低 SDK | 21（Android 5.0） |
| 目标 SDK | 35 |

---

## 2. 需要修改的文件列表

### 2.1 现有文件修改

| 文件 | 修改原因 | 修改内容 |
|------|---------|---------|
| `latin/LatinIME.java` | 核心入口 | 初始化 `SignInputManager`；接入 Sign 模式文字提交拦截；`onLongPressKey` 处理空格长按触发语音 |
| `latin/inputlogic/InputLogic.java` | 文字拦截 | 在 `commitCurrentAutoCorrection()` / `onTextInput()` 前插入 Sign 模式预处理钩子 |
| `keyboard/KeyboardActionListenerImpl.kt` | 事件实现 | 转发 `onLongPressKey(CODE_SPACE)` 到语音识别启动逻辑 |
| `latin/suggestions/SuggestionStripView.kt` | UI 扩展 | 添加 Sign 模式状态指示器；绑定 `SIGN_MODE` 工具栏按钮点击事件 |
| `latin/utils/ToolbarUtils.kt` | 工具栏按钮 | `ToolbarKey` 枚举新增 `SIGN_MODE` 条目 |
| `keyboard/internal/KeyboardIconsSet.kt` | 图标映射 | 添加 Sign 模式图标资源映射 |
| `latin/settings/Settings.java` | 设置 Key | 新增 Sign 相关 SharedPreferences Key 常量 |
| `latin/settings/SettingsValues.java` | 设置读取 | 读取 `PREF_SIGN_INPUT_ENABLED`、`PREF_SIGN_API_URL` |
| `latin/database/Database.kt` | 数据库扩展 | 注册 `SignInputCacheEntity` 实体；迁移版本号 |
| `app/build.gradle.kts` | 依赖 | 新增 OkHttp（网络请求）、协程依赖 |
| `res/layout/main_keyboard_frame.xml` | 布局 | 在 `strip_container` 上方插入 `sign_preview_bar` |
| `res/layout/strip_container.xml` | 工具栏 | Sign 模式图标按钮区域 |

### 2.2 新增文件（全部放入 `signinput/` 包）

| 文件 | 职责 |
|------|------|
| `signinput/SignInputManager.kt` | 主控制器，协调缓存 + API |
| `signinput/SignInputMode.kt` | 模式枚举：`NORMAL` / `SIGN` |
| `signinput/ui/SignPreviewView.kt` | 预览栏 View（原文 ↔ 优化后对比） |
| `signinput/voice/SignVoiceRecognizer.kt` | 语音识别封装（SpeechRecognizer） |
| `signinput/voice/VoiceRecognitionCallback.kt` | 识别结果回调接口 |
| `signinput/cache/CacheManager.kt` | 四级缓存调度器 |
| `signinput/cache/L1MemoryCache.kt` | L1：内存 LRU 缓存 |
| `signinput/cache/L2SqliteCache.kt` | L2：Room SQLite 缓存 |
| `signinput/cache/L3RemoteCache.kt` | L3：HTTP 请求 BFF Redis |
| `signinput/api/SignInputApiClient.kt` | BFF API 客户端（OkHttp） |
| `signinput/api/SignInputApiModels.kt` | 请求/响应数据模型 |
| `signinput/db/SignInputCacheEntity.kt` | Room 实体 |
| `signinput/db/SignInputCacheDao.kt` | Room DAO |
| `res/layout/sign_preview_bar.xml` | 预览栏布局 |
| `res/drawable/ic_sign_mode.xml` | Sign 模式图标 |

---

## 3. 新增模块规划

### 3.1 模块架构图

```
┌────────────────────────────────────────────────────────┐
│                    LatinIME (入口)                      │
│  onLongPressKey(SPACE) ──────────────────────────────► │
│  onEvent / onTextInput ──────────────────────────────► │
└────────────────────────────────────────────────────────┘
              │                          │
              ▼                          ▼
  ┌──────────────────────┐   ┌──────────────────────────┐
  │  SignVoiceRecognizer  │   │     SignInputManager      │
  │  - SpeechRecognizer  │   │  - 模式状态管理           │
  │  - 模糊发音识别       │   │  - 文字预处理拦截         │
  │  - 结果回调           │   │  - 协调 Cache + API       │
  └──────────────────────┘   └──────────────────────────┘
                                          │
                     ┌────────────────────┼────────────────────┐
                     ▼                    ▼                    ▼
           ┌────────────────┐  ┌────────────────┐  ┌────────────────┐
           │  CacheManager  │  │  SignPreviewView│  │   Settings     │
           │  四级缓存       │  │  预览栏 UI      │  │  模式持久化    │
           └────────────────┘  └────────────────┘  └────────────────┘
                     │
        ┌────────────┼─────────────┬──────────────┐
        ▼            ▼             ▼              ▼
   ┌─────────┐ ┌─────────┐ ┌──────────┐ ┌──────────────┐
   │L1 Memory│ │L2 SQLite│ │L3 Remote │ │  L4 LLM/BFF  │
   │ LRU Map │ │  Room   │ │ (Redis)  │ │  AI 重构     │
   └─────────┘ └─────────┘ └──────────┘ └──────────────┘
```

### 3.2 功能模块详细设计

#### 3.2.1 手语语序优化模式（Sign Mode）

**触发逻辑**：
1. 用户通过工具栏 `SIGN_MODE` 按钮切换模式
2. 进入 Sign 模式后，用户正常打字输入手语语序文字
3. 用户按下「发送」键（Enter）或显式触发优化时，拦截文字
4. 经四级缓存查询 → 返回标准汉语重构结果
5. 在预览栏展示对比，用户确认后提交

**拦截点**（`InputLogic.java`）：
```
onCodeInput(CODE_ENTER) 
  ↓ if (signMode && hasComposing)
  ↓ SignInputManager.optimizeText(rawText)
  ↓ 显示预览栏
  ↓ 等待用户确认 / 自动提交
```

#### 3.2.2 预览栏（SignPreviewView）

**布局位置**：`main_keyboard_frame.xml` 中 `strip_container` 上方（独立一行）

**UI 结构**：
```xml
<LinearLayout id="sign_preview_bar" visibility="gone">
  <TextView id="tv_original"    text="原始：你 吃饭 没有" />
  <ImageView id="iv_arrow"      src="→" />
  <TextView id="tv_optimized"   text="优化：你吃饭了吗？" />
  <Button   id="btn_confirm"    text="✓" />
  <Button   id="btn_cancel"     text="✗" />
</LinearLayout>
```

**状态机**：
- `HIDDEN` → （激活 Sign 模式）→ `IDLE`
- `IDLE` → （输入文字 + 触发）→ `LOADING`
- `LOADING` → （API/缓存返回）→ `PREVIEW`
- `PREVIEW` → （确认/取消）→ `IDLE`

#### 3.2.3 语音输入（SignVoiceRecognizer）

**触发方式**：长按空格键（已有 `onLongPressKey(CODE_SPACE)` 回调）

**实现方案**：
- 使用 Android 原生 `SpeechRecognizer`（不跳转其他 IME）
- 注册 `RecognitionListener`，在 `onResults()` 中将语音文字回传 `LatinIME.onTextInput()`
- 模糊发音识别：通过 BFF 服务端配置宽松语音模型（非客户端处理）
- 需申请 `RECORD_AUDIO` 权限

**与现有 Voice 功能的区分**：
- HeliBoard 现有 Voice（工具栏图标）= 跳转系统输入法
- Sign-Input 新增 Voice（长按空格）= 原生识别，结果走 Sign 模式优化流程

#### 3.2.4 四级缓存（CacheManager）

```
输入文字（key = MD5(rawText)）
    │
    ├─ L1 命中 → 直接返回（< 1ms）
    │
    ├─ L2 命中 → 写 L1 → 返回（< 5ms，SQLite 查询）
    │
    ├─ L3 命中 → 写 L1/L2 → 返回（< 50ms，HTTP Redis）
    │
    └─ L4 调用 → LLM 生成 → 写 L1/L2/L3 → 返回（< 2000ms）
```

**L1 内存缓存**：
- 数据结构：`LinkedHashMap`（LRU 策略）
- 容量：最多 100 条
- 生命周期：随进程，重启清空

**L2 SQLite 缓存（Room）**：
```kotlin
@Entity(tableName = "sign_input_cache")
data class SignInputCacheEntity(
    @PrimaryKey val rawTextHash: String,    // MD5
    val rawText: String,
    val optimizedText: String,
    val createdAt: Long,
    val hitCount: Int = 0
)
```

**L3 Remote（Redis via BFF）**：
- `GET /api/cache/sign?hash={md5}`
- `POST /api/cache/sign` body: `{hash, raw, optimized}`

**L4 LLM（BFF）**：
- `POST /api/sign/optimize` body: `{text: "你 吃饭 没有"}`
- 响应：`{optimized: "你吃饭了吗？", confidence: 0.95}`

---

## 4. 集成步骤

### Phase 0：环境准备（1天）

```bash
# 1. Fork HeliBoard，修改 applicationId
applicationId = "com.signinput.keyboard"
versionName   = "1.0.0-sign"

# 2. 修改 app 名称（strings.xml）
<string name="english_ime_name">Sign Input</string>

# 3. 添加网络依赖（build.gradle.kts）
implementation("com.squareup.okhttp3:okhttp:4.12.0")
implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
```

### Phase 1：基础架构搭建（2天）

**任务分发：backend-developer（服务端 BFF API 接口定义）**
- `POST /api/sign/optimize`
- `GET/POST /api/cache/sign`

**任务分发：database-developer**
- 新增 `SignInputCacheEntity` 和 `SignInputCacheDao`
- 数据库版本迁移（version +1）

**任务分发：frontend-developer**
- `sign_preview_bar.xml` 布局文件
- `SignPreviewView.kt` View 类

### Phase 2：Sign 模式切换（2天）

**任务分发：frontend-developer**
1. `ToolbarUtils.kt` 新增 `SIGN_MODE` 到 `ToolbarKey` 枚举
2. `KeyboardIconsSet.kt` 注册图标
3. `SuggestionStripView.kt` 绑定按钮点击 → 通知 `LatinIME`

**任务分发：backend-developer（客户端逻辑）**
1. `SignInputMode.kt` 枚举
2. `Settings.java` 新增常量
3. `LatinIME.java` 新增 `toggleSignMode()` 方法

### Phase 3：文字拦截 + 四级缓存（3天）

**任务分发：backend-developer（客户端逻辑）**
1. `SignInputApiClient.kt` — OkHttp 客户端
2. `CacheManager.kt` — 四级缓存调度
3. `L1MemoryCache.kt` — LRU 实现
4. `L2SqliteCache.kt` — Room 查询封装
5. `L3RemoteCache.kt` — HTTP 缓存接口
6. `SignInputManager.kt` — 主控制器

**修改点**：
```java
// InputLogic.java — onCodeInput 入口处插入 Sign 拦截
if (codePoint == CODE_ENTER && mLatinIME.isSignModeActive()) {
    String raw = getCurrentComposingText();
    mLatinIME.triggerSignOptimize(raw);  // 异步，展示 PreviewBar
    return InputTransaction.CONSUMED;
}
```

### Phase 4：语音输入（2天）

**任务分发：frontend-developer**
1. 权限声明：`AndroidManifest.xml` 添加 `RECORD_AUDIO`
2. 权限申请 UI 流程

**任务分发：backend-developer（客户端逻辑）**
1. `SignVoiceRecognizer.kt` — `SpeechRecognizer` 封装
2. `LatinIME.java` 修改 `onLongPressKey`：
   ```java
   case Constants.CODE_SPACE:
       mSignVoiceRecognizer.startListening();
       break;
   ```

### Phase 5：预览栏集成（1天）

**任务分发：frontend-developer**
1. `main_keyboard_frame.xml` 插入 `sign_preview_bar`
2. `LatinIME.java` 驱动 `SignPreviewView` 状态机
3. 确认/取消按钮绑定

### Phase 6：联调测试（2天）

1. 端到端流程测试：输入 → 缓存查询 → LLM → 预览 → 提交
2. 语音识别测试
3. 模式切换持久化测试
4. 性能测试（L1/L2 缓存命中率）

---

## 5. 风险评估

| 风险 | 严重程度 | 概率 | 缓解方案 |
|------|---------|------|---------|
| **Android IME + SpeechRecognizer 兼容性** — 部分机型 SpeechRecognizer 在 IME 进程中异常 | 高 | 中 | 优先在主流机型测试；备用方案：跳转系统语音再回传 |
| **InputLogic 拦截点破坏原有逻辑** — onCodeInput 改动可能导致某些 App 出现输入异常 | 高 | 低 | 用 feature flag 控制；Sign 模式关闭时完全不触发新逻辑 |
| **网络延迟影响输入体验** — L4 LLM 响应 > 2s | 中 | 高 | L1/L2/L3 缓存命中时无感知；L4 调用时 PreviewBar 显示 Loading 动画 |
| **OkHttp 在 IME 进程中的限制** — 部分严格 SELinux 策略设备可能阻断网络 | 中 | 低 | 使用 Android WorkManager 或 Service 做后台请求代理 |
| **PreviewBar 高度影响键盘可视空间** — 屏幕小的设备体验差 | 低 | 中 | PreviewBar 仅在 Sign 模式活跃时显示；高度控制在 40dp 以内 |
| **HeliBoard 上游版本升级冲突** — 合并时出现 git conflict | 低 | 高 | 所有 Sign 功能代码隔离在 `signinput/` 包内；减少对原文件的侵入性修改 |
| **RECORD_AUDIO 权限被用户拒绝** | 低 | 中 | 优雅降级：权限不足时长按空格保持原有语言切换功能 |

### 5.1 架构隔离原则（降低整体风险）

```
原则：最小侵入，最大隔离

修改原文件：仅在必要的钩子处插入 1-2 行代码
新增功能：完全封装在 signinput/ 包内
开关控制：所有新功能受 Feature Flag 保护
  → PREF_SIGN_INPUT_ENABLED = false（默认关闭）
  → 关闭时对原 HeliBoard 零影响
```

### 5.2 优先级建议

```
P0（必须完成）：
  - Sign 模式切换按钮
  - 文字拦截 + API 调用
  - PreviewBar 基础版

P1（重要）：
  - 四级缓存（L1+L4 先实现，L2/L3 后补）
  - 语音输入（长按空格）

P2（增强）：
  - L2 SQLite 缓存
  - L3 Redis 远程缓存
  - 离线模式支持
```

---

## 附录 A：关键类路径速查

```
输入法服务入口:    app/src/main/java/helium314/keyboard/latin/LatinIME.java
键盘视图:         app/src/main/java/helium314/keyboard/keyboard/MainKeyboardView.java
输入逻辑:         app/src/main/java/helium314/keyboard/latin/inputlogic/InputLogic.java
候选词栏视图:     app/src/main/java/helium314/keyboard/latin/suggestions/SuggestionStripView.kt
键盘切换器:       app/src/main/java/helium314/keyboard/keyboard/KeyboardSwitcher.java
工具栏按钮枚举:   app/src/main/java/helium314/keyboard/latin/utils/ToolbarUtils.kt
按键事件接口:     app/src/main/java/helium314/keyboard/keyboard/KeyboardActionListener.java
长按事件追踪:     app/src/main/java/helium314/keyboard/keyboard/PointerTracker.java
数据库:           app/src/main/java/helium314/keyboard/latin/database/Database.kt
设置值:           app/src/main/java/helium314/keyboard/latin/settings/SettingsValues.java
图标集:           app/src/main/java/helium314/keyboard/keyboard/internal/KeyboardIconsSet.kt
按键代码定义:     app/src/main/java/helium314/keyboard/keyboard/internal/keyboard_parser/floris/KeyCode.kt
主界面布局:       app/src/main/res/layout/main_keyboard_frame.xml
候选词栏布局:     app/src/main/res/layout/strip_container.xml
输入视图根布局:   app/src/main/res/layout/input_view.xml
```

## 附录 B：新增包结构

```
app/src/main/java/helium314/keyboard/signinput/
├── SignInputManager.kt          # 主控制器
├── SignInputMode.kt             # 枚举：NORMAL / SIGN
├── ui/
│   └── SignPreviewView.kt       # 预览栏 View
├── voice/
│   ├── SignVoiceRecognizer.kt   # SpeechRecognizer 封装
│   └── VoiceRecognitionCallback.kt
├── cache/
│   ├── CacheManager.kt          # 四级缓存调度
│   ├── L1MemoryCache.kt         # 内存 LRU
│   ├── L2SqliteCache.kt         # Room 封装
│   └── L3RemoteCache.kt         # Redis via BFF
├── api/
│   ├── SignInputApiClient.kt    # OkHttp 客户端
│   └── SignInputApiModels.kt    # 数据模型
└── db/
    ├── SignInputCacheEntity.kt  # Room 实体
    └── SignInputCacheDao.kt     # Room DAO
```
