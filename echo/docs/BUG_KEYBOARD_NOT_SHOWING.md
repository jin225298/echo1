# Bug 报告：输入法切换后键盘不显示

## 基本信息

| 项目 | 内容 |
|------|------|
| 报告日期 | 2026-03-15 |
| 报告人 | 产品测试员 |
| 严重程度 | 🔴 致命（阻止上线） |
| 影响版本 | 当前版本 |
| 复现率 | 100%（必现） |

---

## 一、问题描述

用户在系统设置中将输入法切换到「Sign Input」后，点击任何输入框，**键盘界面完全不弹出**，无法进行任何文字输入。

**复现步骤：**
1. 安装 Sign Input APK
2. 进入系统设置 → 语言与输入法 → 启用「Sign Input」
3. 将「Sign Input」设为默认输入法
4. 打开任意 App（如短信、备忘录）
5. 点击文本输入框
6. **预期结果**：键盘弹出，可正常输入
7. **实际结果**：键盘不出现，无任何响应

---

## 二、根因分析

### 🔴 根本原因：`ComposeView` 缺失 `ViewTreeLifecycleOwner` 绑定

**问题位置：** `SignInputIME.kt` → `onCreateInputView()` 方法

**触发机制：**

```
onCreateInputView() 被调用
    └─→ PreviewViewController.createView()
            └─→ ComposeView(context).apply { setContent { ... } }
                        │
                        ▼
         IME 框架将返回的 View attach 到 IME 窗口
                        │
                        ▼
         ComposeView.onAttachedToWindow() 被触发
                        │
                        ▼
         Compose 运行时调用 findViewTreeLifecycleOwner()
                        │
                        ▼
              ❌ 返回 null！（未注册）
                        │
                        ▼
         抛出 IllegalStateException:
         "ViewTreeLifecycleOwner not found from ..."
                        │
                        ▼
         IME 服务崩溃 → 键盘窗口不显示
```

**关键代码（`SignInputIME.kt` L146-173）：**

```kotlin
override fun onCreateInputView(): View {
    lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
    lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

    previewViewController = PreviewViewController(this).apply { ... }

    keyboardViewController = KeyboardViewController(
        context = this, ...
    )

    // ❌ 这里返回的 rootView 没有绑定 ViewTreeLifecycleOwner
    // ❌ ComposeView attach 到窗口时会崩溃
    return keyboardViewController.createView(previewViewController.createView())
}
```

**`SignInputIME` 虽然实现了 `LifecycleOwner`，但从未将自身注册到视图树：**

```kotlin
// ❌ 以下三行代码在整个项目中完全不存在：
// ViewTreeLifecycleOwner.set(rootView, this)
// ViewTreeViewModelStoreOwner.set(rootView, this)
// ViewTreeSavedStateRegistryOwner.set(rootView, this)
```

**全局搜索验证（项目中无任何 ViewTree 绑定代码）：**
- `ViewTreeLifecycleOwner` — **未找到**
- `ViewTreeSavedStateRegistryOwner` — **未找到**
- `setViewCompositionStrategy` — **未找到**

### 说明：为什么 IME 场景特别容易出这个问题

`Activity` 和 `Fragment` 会自动设置 `ViewTreeLifecycleOwner`，因此普通 Compose 使用无需手动设置。
但 `InputMethodService` **不是** `Activity`/`Fragment`，其 IME 窗口中没有任何默认的 `ViewTreeLifecycleOwner`。
在 IME 中使用 `ComposeView` **必须手动注册**，否则必然崩溃。

---

## 三、问题清单（按优先级排序）

### 🔴 P0 — 致命（直接导致键盘不显示）

| Bug ID | 文件 | 行号 | 问题描述 |
|--------|------|------|---------|
| BUG-KB-01 | `SignInputIME.kt` | L146~173 | `onCreateInputView()` 未调用 `ViewTreeLifecycleOwner.set(rootView, this)`，导致 `ComposeView` attach 时崩溃 |
| BUG-KB-02 | `SignInputIME.kt` | L146~173 | `ViewTreeSavedStateRegistryOwner` 未绑定，Compose 初始化完整性依赖此接口 |
| BUG-KB-03 | `SignInputIME.kt` | L146~173 | `ViewTreeViewModelStoreOwner` 未绑定，Compose 运行时完整依赖项缺失 |

### 🟠 P1 — 严重（修复 P0 后仍存在风险）

| Bug ID | 文件 | 行号 | 问题描述 |
|--------|------|------|---------|
| BUG-KB-04 | `PreviewViewController.kt` | L114~130 | `ComposeView` 未设置 `ViewCompositionStrategy`，使用默认的 `DisposeOnDetachedFromWindow`；在 IME 场景中视图通常不会 detach，会导致 Compose 状态无法回收（内存泄漏） |
| BUG-KB-05 | `SignInputIME.kt` | L147~148 | `onCreateInputView()` 触发 `ON_START`/`ON_RESUME`，但 `onWindowHidden()` 没有对应的 `ON_PAUSE`，键盘隐藏后 Lifecycle 状态残留在 RESUMED，影响所有依赖 Lifecycle 的组件（Coroutine、Flow collect 等） |

### 🟡 P2 — 一般（功能缺陷）

| Bug ID | 文件 | 行号 | 问题描述 |
|--------|------|------|---------|
| BUG-KB-06 | `SignInputIME.kt` | L185~198 | `onFinishInput()` 仅停止语音和清空 Buffer，未触发 `ON_PAUSE`/`ON_STOP` 生命周期事件，导致 Lifecycle-aware 组件生命周期管理不正确 |
| BUG-KB-07 | `SignInputIME.kt` | L220~232 | `onDestroy()` 触发 `ON_DESTROY` 时缺少 `ON_PAUSE` → `ON_STOP` → `ON_DESTROY` 的完整过渡，`LifecycleRegistry` 状态机可能抛出异常 |

---

## 四、修复建议

### 修复方向（不写代码，仅描述思路）

**针对 BUG-KB-01/02/03（P0 必须修复）：**
- 在 `onCreateInputView()` 返回视图前，在**返回的根视图**上调用：
  - `ViewTreeLifecycleOwner.set(rootView, this@SignInputIME)`
  - `ViewTreeViewModelStoreOwner.set(rootView, ...)`
  - `ViewTreeSavedStateRegistryOwner.set(rootView, ...)`
- 由于 `InputMethodService` 不实现 `SavedStateRegistryOwner`，需要额外持有一个 `SavedStateRegistry` 实例，或使用 `AbstractSavedStateViewModelFactory` 等辅助类

**针对 BUG-KB-04（P1）：**
- 在 `PreviewViewController.createView()` 中，对 `ComposeView` 设置：
  - `setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnLifecycleDestroyed(lifecycleOwner))`
  - 这可以确保 IME 销毁时 Compose 状态正确释放

**针对 BUG-KB-05/06/07（P1/P2）：**
- 在 `onWindowShown()` 中触发 `ON_RESUME`（键盘可见时）
- 在 `onWindowHidden()` 中触发 `ON_PAUSE`（键盘隐藏时）
- 在 `onDestroy()` 前确保状态过渡：`RESUMED → PAUSED → STOPPED → DESTROYED`

---

## 五、相关代码片段

### 5.1 问题代码：`onCreateInputView()` 完整流程

```kotlin
// SignInputIME.kt L146-173
override fun onCreateInputView(): View {
    // ⚠️ 此处触发 ON_START/ON_RESUME，但没有 ON_PAUSE 的对称处理
    lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
    lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

    previewViewController = PreviewViewController(this).apply {
        onApply = { optimizedText -> applyOptimizedText(optimizedText) }
        onDismiss = { Timber.d("Preview bar dismissed by user") }
    }

    keyboardViewController = KeyboardViewController(
        context = this,
        onKey = ::onKeyInput,
        onSpaceLongPress = ::startVoiceInput,
        onModeSwitch = ::switchMode,
        onDelete = ::onDeleteKey,
        onEnter = ::onEnterKey
    )

    // ❌ 返回视图前，没有任何 ViewTreeLifecycleOwner 绑定代码
    //    ComposeView 在 attach 到 IME 窗口时将抛出 IllegalStateException
    return keyboardViewController.createView(previewViewController.createView())
}
```

### 5.2 问题代码：`ComposeView` 创建（无 ViewCompositionStrategy 设置）

```kotlin
// PreviewViewController.kt L114-130
fun createView(): View {
    return ComposeView(context).apply {
        // ❌ 未设置 ViewCompositionStrategy
        // ❌ 未设置 setViewTreeLifecycleOwner（无法在这里设置，需在根视图设置）
        setContent {
            PreviewBar(
                state = uiState,
                onApplyClick = { ... },
                onDismissClick = { ... }
            )
        }
    }
}
```

### 5.3 对比：标准 IME + Compose 正确实现（参考模式）

```kotlin
// ✅ 正确的实现模式（仅描述，不修改实际代码）
override fun onCreateInputView(): View {
    val rootView = buildKeyboardLayout() // 构建视图

    // 必须在返回前注册到视图树
    ViewTreeLifecycleOwner.set(rootView, this)
    ViewTreeViewModelStoreOwner.set(rootView, viewModelStore)
    ViewTreeSavedStateRegistryOwner.set(rootView, savedStateRegistry)

    return rootView
}
```

---

## 六、测试结论

### 🔴 测试不通过 — 阻止上线

**核心键盘功能（100% 不可用）：**

| 测试项 | 状态 | 原因 |
|--------|------|------|
| 输入法切换后键盘弹出 | ❌ 失败 | ViewTreeLifecycleOwner 未设置，ComposeView 崩溃 |
| 文字输入 | ❌ 无法测试 | 键盘不显示 |
| 删除键功能 | ❌ 无法测试 | 键盘不显示 |
| 语音输入 | ❌ 无法测试 | 键盘不显示 |
| 模式切换 | ❌ 无法测试 | 键盘不显示 |

### 必须修复项（P0 阻塞）

1. **BUG-KB-01**: `onCreateInputView()` 中为根视图设置 `ViewTreeLifecycleOwner` — **最高优先级**
2. **BUG-KB-02**: 绑定 `ViewTreeSavedStateRegistryOwner` — **配套必须完成**
3. **BUG-KB-03**: 绑定 `ViewTreeViewModelStoreOwner` — **配套必须完成**

### 建议修复项（P1，修复后仍可能出现稳定性问题）

4. **BUG-KB-04**: 设置 `ComposeView.setViewCompositionStrategy` 防止内存泄漏
5. **BUG-KB-05/06/07**: 完善 Lifecycle 状态机，补全 `ON_PAUSE`/`ON_STOP` 事件

---

*测试签字：产品测试员 | 2026-03-15*  
*结论：❌ 不通过 — 存在 P0 致命 Bug，键盘完全不可用，打回高级程序员修复*
