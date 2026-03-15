# Fcitx5-SignInput 架构设计文档

## 1. 需求分析

### 1.1 核心功能需求
| 功能 | 描述 | 优先级 |
|------|------|--------|
| **预览栏** | 语音/打字输入先显示在预览栏，按回车才提交到目标 App | P0 |
| **手语优化按钮** | 点击手语图标调用 LLM 优化语序（支持多版本切换） | P0 |
| **语音输入 (ASR)** | 长按空格触发 Android SpeechRecognizer 语音识别 | P0 |
| **文本编辑** | 预览栏支持删除、修改、光标移动 | P0 |
| **拼音输入** | 保留 Fcitx5 原有的中文拼音输入能力 | P0 |

### 1.2 Sign Mode 工作流程
```
用户开启 Sign Mode
    │
    ├─→ 打字输入 → 预览栏暂存 → 按回车 → 提交到 App ✅
    │
    ├─→ 长按空格 → ASR 识别 → 预览栏显示 → 按回车 → 提交 ✅
    │
    └─→ 点击手语图标 → LLM 优化 → 预览栏显示优化版本 → 按回车 → 提交 ✅
```

## 2. 系统架构

### 2.1 Fcitx5 Android 架构分层

```
┌─────────────────────────────────────────────┐
│           UI Layer (Kotlin/Compose)         │
│  - MainKeyboardView (键盘视图)              │
│  - CandidateView (候选词栏)                 │
│  + SignPreviewBar (新增：预览栏)            │
│  + SignModeButton (新增：手语按钮)          │
└─────────────────────────────────────────────┘
                    │
                    ▼ InputEvent
┌─────────────────────────────────────────────┐
│        Input Processing Layer (C++/Kotlin)  │
│  - AndroidFrontend (JNI 桥接层)             │
│  - Fcitx5 InputContext (输入上下文)         │
│  + SignInputInterceptor (新增：输入拦截器)  │
└─────────────────────────────────────────────┘
                    │
                    ▼ Key Event
┌─────────────────────────────────────────────┐
│         Engine Layer (C++ Libraries)        │
│  - Pinyin Engine (拼音引擎)                 │
│  - LibIME (整句输入引擎)                    │
│  + ASR Plugin (新增：语音识别插件)          │
└─────────────────────────────────────────────┘
```

### 2.2 模块划分

| 模块 | 位置 | 职责 |
|------|------|------|
| **SignPreviewView** | `app/src/main/java/.../ui/signinput/` | 预览栏 UI，包含文本显示、手语按钮 |
| **SignInputInterceptor** | `app/src/main/java/.../inputlogic/` | 拦截按键事件，管理 Sign Mode 状态 |
| **ASRManager** | `app/src/main/java/.../asr/` | 封装 Android SpeechRecognizer |
| **LLMOptimizer** | `app/src/main/java/.../llm/` | 调用后端 API 优化语序 |
| **SignModeManager** | `app/src/main/java/.../settings/` | Sign Mode 开关和状态管理 |

### 2.3 数据流图

```
用户按键
    │
    ▼
AndroidInputConnection.commitText()
    │
    ▼
FcitxInputConnection.intercept() ← [SignInputInterceptor]
    │
    ├─→ [Sign Mode OFF] → Fcitx5 InputContext → 直接上屏 ✅
    │
    └─→ [Sign Mode ON] → SignPreviewView.appendText()
             │
             ├─→ 退格键 → 删除预览栏最后一个字符
             │
             ├─→ 回车键 → FcitxInputConnection.commitText(预览文本)
             │
             ├─→ 手语按钮 → LLMOptimizer.optimize() → 更新预览
             │
             └─→ 长按空格 → ASRManager.startListening() → 识别结果 → 预览
```

## 3. 关键技术点

### 3.1 Fcitx5 关键类

| 类名 | 路径 | 作用 | 修改策略 |
|------|------|------|----------|
| `FcitxInputConnection` | `app/src/main/java/org/fcitx/fcitx5/android/input/` | 实现 Android InputConnection 接口 | 添加 interceptCommitText() 方法 |
| `MainKeyboardView` | `app/src/main/java/org/fcitx/fcitx5/android/ui/keyboard/` | 主键盘视图 | 在上方添加预览栏容器 |
| `CandidateView` | `app/src/main/java/org/fcitx/fcitx5/android/ui/candidate/` | 候选词栏 | 调整高度，与预览栏协调 |
| `FcitxIME` | `app/src/main/java/org/fcitx/fcitx5/android/FcitxIME.kt` | InputMethodService 实现 | 添加 Sign Mode 管理器 |

### 3.2 需要实现的接口

```kotlin
// 1. 输入拦截器接口
interface SignInputInterceptor {
    fun shouldIntercept(): Boolean  // 是否应该拦截
    fun onTextCommit(text: String): Boolean  // 返回 true 表示已拦截
    fun onKeyEvent(keyCode: Int): Boolean  // 处理特殊按键
}

// 2. ASR 管理器接口
interface ASRManager {
    fun startListening(callback: (String) -> Unit)
    fun cancel()
    fun isListening(): Boolean
}

// 3. LLM 优化器接口
interface LLMOptimizer {
    fun optimize(text: String, callback: (List<String>) -> Unit)
}

// 4. 预览栏 View
class SignPreviewView : LinearLayout {
    fun show(text: String)
    fun appendText(text: String)
    fun hide()
    fun getText(): String
    fun setOnOptimizeListener(listener: (String) -> Unit)
}
```

## 4. 实施路线图

### Phase 0: 环境准备 (已完成)
- [x] Clone Fcitx5 Android 仓库
- [ ] 成功编译并运行原生版本
- [ ] 理解项目结构和构建系统

**验收标准**: 能在模拟器/真机上运行 Fcitx5 原生版本

### Phase 1: UI 层改造
**目标**: 在键盘上方添加预览栏

**关键任务**:
1. 创建 `SignPreviewView.kt` - 预览栏 UI 组件
2. 修改 `main_keyboard_layout.xml` - 在键盘上方添加预览栏容器
3. 修改 `CandidateView.kt` - 调整高度避免遮挡
4. 添加手语图标资源 `ic_sign_mode.xml`

**预计修改文件**:
- `app/src/main/res/layout/main_keyboard_view.xml`
- `app/src/main/java/org/fcitx/fcitx5/android/ui/keyboard/MainKeyboardView.kt`
- `app/src/main/java/org/fcitx/fcitx5/android/ui/candidate/CandidateView.kt`
- `app/src/main/res/drawable/ic_sign_mode.xml` (新建)
- `app/src/main/java/org/fcitx/fcitx5/android/ui/signinput/SignPreviewView.kt` (新建)

**验收标准**: 
- 预览栏显示在键盘上方
- 手语按钮可点击
- 颜色与候选栏一致

### Phase 2: 输入拦截层
**目标**: 实现 Sign Mode 输入拦截逻辑

**关键任务**:
1. 创建 `SignModeManager` - 管理 Sign Mode 开关状态
2. 创建 `SignInputInterceptor` - 拦截 InputConnection 的 commitText
3. 修改 `FcitxInputConnection` - 添加拦截逻辑
4. 实现预览栏文本管理（删除、编辑、提交）

**预计修改文件**:
- `app/src/main/java/org/fcitx/fcitx5/android/FcitxIME.kt`
- `app/src/main/java/org/fcitx/fcitx5/android/input/FcitxInputConnection.kt`
- `app/src/main/java/org/fcitx/fcitx5/android/inputlogic/SignModeManager.kt` (新建)
- `app/src/main/java/org/fcitx/fcitx5/android/inputlogic/SignInputInterceptor.kt` (新建)

**验收标准**:
- Sign Mode 开启时，打字内容只显示在预览栏
- 按回车键才提交到目标 App
- 退格键可删除预览栏文字

### Phase 3: ASR 插件
**目标**: 实现长按空格触发语音识别

**关键任务**:
1. 创建 `ASRManager` - 封装 Android SpeechRecognizer
2. 修改键盘长按事件处理 - 空格键长按触发 ASR
3. 识别结果自动填入预览栏

**预计修改文件**:
- `app/src/main/java/org/fcitx/fcitx5/android/asr/ASRManager.kt` (新建)
- `app/src/main/java/org/fcitx/fcitx5/android/ui/keyboard/MainKeyboardView.kt` (修改长按逻辑)
- `app/src/main/java/org/fcitx/fcitx5/android/inputlogic/SignInputInterceptor.kt`

**验收标准**:
- 长按空格启动语音识别
- 识别结果显示在预览栏
- 支持取消识别

### Phase 4: LLM 集成
**目标**: 手语按钮调用后端 API 优化语序

**关键任务**:
1. 创建 `LLMOptimizer` - 调用后端优化 API
2. 手语按钮点击事件处理
3. 多版本文本切换（长按预览栏）

**预计修改文件**:
- `app/src/main/java/org/fcitx/fcitx5/android/llm/LLMOptimizer.kt` (新建)
- `app/src/main/java/org/fcitx/fcitx5/android/ui/signinput/SignPreviewView.kt`
- `app/src/main/java/org/fcitx/fcitx5/android/inputlogic/SignInputInterceptor.kt`

**验收标准**:
- 点击手语图标后显示优化版本
- 支持多个优化版本切换
- 优化结果正确显示在预览栏

### Phase 5: 测试和优化
**目标**: 功能完整性验证和性能优化

**关键任务**:
1. 各场景功能测试（微信、短信、浏览器等）
2. 性能优化（减少延迟、内存占用）
3. 兼容性测试（不同 Android 版本）
4. Bug 修复

**验收标准**:
- 所有核心功能正常工作
- 无明显性能问题
- APK 大小合理（<35MB）

## 5. 风险和挑战

### 5.1 技术难点

| 风险 | 影响 | 概率 | 应对方案 |
|------|------|------|----------|
| Fcitx5 InputConnection 拦截机制复杂 | 高 | 中 | 深入阅读源码，参考其他 IME 实现 |
| C++ 层和 Kotlin 层交互 | 中 | 高 | 优先在 Kotlin 层实现，必要时修改 JNI |
| 长按空格与原有功能冲突 | 中 | 高 | 仅在 Sign Mode 开启时生效 |
| LLM API 延迟影响体验 | 中 | 中 | 添加加载动画，支持超时回退 |

### 5.2 依赖项

- **Android SpeechRecognizer**: 需要麦克风权限
- **后端 LLM API**: 需要网络权限和 API 端点
- **Fcitx5 源码稳定性**: 基于特定 commit 或 tag

### 5.3 备选方案

如果 Fcitx5 输入拦截过于复杂：
1. 考虑使用 Fcitx5 的 Preedit 机制暂存文本
2. 或者在应用层实现一个透明的 InputFilter
3. 极端情况下回到 HeliBoard 方案作为备选

## 6. 下一步行动

1. **立即执行**: Phase 0 - 编译运行 Fcitx5 原生版本
2. **并行进行**: 创建基础 UI 组件（SignPreviewView）
3. **逐步推进**: 按照 Phase 1→2→3→4→5顺序实施

---

**文档版本**: 1.0  
**创建时间**: 2026-03-15  
**最后更新**: 2026-03-15
