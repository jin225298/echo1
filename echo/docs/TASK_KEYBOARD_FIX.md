# 任务分发单：键盘不显示 Bug 修复

## 任务基本信息

| 项目 | 内容 |
|------|------|
| 任务 ID | TASK-KB-FIX-001 |
| 分发日期 | 2026-03-15 |
| 分发人 | 高级程序员 |
| 接收人 | **frontend-developer（Android）** |
| 优先级 | 🔴 P0 阻塞（必须修复，阻止上线） |
| 来源 | Bug 报告 `BUG_KEYBOARD_NOT_SHOWING.md` |
| 截止 | 立即处理 |

---

## 一、问题列表

### 🔴 P0 — 致命（直接导致键盘完全不可用）

| Bug ID | 文件 | 问题描述 | 根因 |
|--------|------|---------|------|
| BUG-KB-01 | `SignInputIME.kt` L146~173 | `onCreateInputView()` 未调用 `ViewTreeLifecycleOwner.set(rootView, this)` | ComposeView attach 到 IME 窗口时调用 `findViewTreeLifecycleOwner()` 返回 null，抛出 `IllegalStateException`，服务崩溃，键盘不显示 |
| BUG-KB-02 | `SignInputIME.kt` L146~173 | `ViewTreeSavedStateRegistryOwner` 未绑定到根视图 | Compose 初始化需要完整的三件套，缺一不可 |
| BUG-KB-03 | `SignInputIME.kt` L146~173 | `ViewTreeViewModelStoreOwner` 未绑定到根视图 | 同上，Compose 运行时完整依赖项缺失 |

> **背景说明**：`Activity`/`Fragment` 会自动设置 `ViewTreeLifecycleOwner`，但 `InputMethodService` **不是** Activity，IME 窗口中没有任何默认的 ViewTree Owner。在 IME 中使用 `ComposeView` **必须手动注册**，否则必然崩溃。

### 🟠 P1 — 严重（修复 P0 后仍存在的稳定性风险）

| Bug ID | 文件 | 问题描述 | 影响 |
|--------|------|---------|------|
| BUG-KB-04 | `PreviewViewController.kt` L114~130 | `ComposeView` 未设置 `ViewCompositionStrategy` | 使用默认 `DisposeOnDetachedFromWindow`；IME 场景中视图通常不会 detach，导致 Compose 状态无法回收，内存泄漏 |
| BUG-KB-05 | `SignInputIME.kt` L147~148 | `onCreateInputView()` 触发 `ON_START`/`ON_RESUME`，但 `onWindowHidden()` 没有对应的 `ON_PAUSE` | Lifecycle 状态残留在 RESUMED，影响所有依赖 Lifecycle 的 Coroutine、Flow collect 等组件 |

### 🟡 P2 — 一般（生命周期完整性）

| Bug ID | 文件 | 问题描述 |
|--------|------|---------|
| BUG-KB-06 | `SignInputIME.kt` L185~198 | `onFinishInput()` 未触发 `ON_PAUSE`/`ON_STOP` 生命周期事件 |
| BUG-KB-07 | `SignInputIME.kt` L220~232 | `onDestroy()` 直接触发 `ON_DESTROY`，缺少 `RESUMED → PAUSED → STOPPED → DESTROYED` 完整过渡，`LifecycleRegistry` 状态机可能抛出异常 |

---

## 二、修复方案

### 2.1 P0 修复：在 `onCreateInputView()` 中绑定 ViewTree Owner

**文件**：`app/src/main/java/com/signinput/ime/SignInputIME.kt`

**当前问题代码（L146~173）：**

```kotlin
override fun onCreateInputView(): View {
    lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
    lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

    previewViewController = PreviewViewController(this).apply { ... }
    keyboardViewController = KeyboardViewController(context = this, ...)

    // ❌ 返回视图前，没有任何 ViewTreeLifecycleOwner 绑定代码
    return keyboardViewController.createView(previewViewController.createView())
}
```

**修复方案（在返回视图前插入三行绑定代码）：**

```kotlin
override fun onCreateInputView(): View {
    lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
    lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

    previewViewController = PreviewViewController(this).apply { ... }
    keyboardViewController = KeyboardViewController(context = this, ...)

    val rootView = keyboardViewController.createView(previewViewController.createView())

    // ✅ 修复 BUG-KB-01/02/03：绑定 ViewTree Owner，Compose 在 IME 中运行的必要条件
    ViewTreeLifecycleOwner.set(rootView, this)
    ViewTreeSavedStateRegistryOwner.set(rootView, this)
    ViewTreeViewModelStoreOwner.set(rootView, this)

    return rootView
}
```

**所需新增 import（如缺失请添加）：**

```kotlin
import androidx.lifecycle.ViewTreeLifecycleOwner
import androidx.savedstate.ViewTreeSavedStateRegistryOwner
import androidx.lifecycle.ViewTreeViewModelStoreOwner
```

> ⚠️ 注意：`SignInputIME` 当前已实现 `LifecycleOwner`，但需要同时实现 `SavedStateRegistryOwner` 和 `ViewModelStoreOwner`，或持有对应实例。请确认类声明是否已实现这两个接口，若未实现请一并补全。

### 2.2 P1 修复：ComposeView 设置 ViewCompositionStrategy

**文件**：`app/src/main/java/com/signinput/ime/ui/preview/PreviewViewController.kt`

**修复位置（`createView()` 方法中）：**

```kotlin
fun createView(): View {
    return ComposeView(context).apply {
        // ✅ 修复 BUG-KB-04：使用 DisposeOnLifecycleDestroyed 防止内存泄漏
        setViewCompositionStrategy(
            ViewCompositionStrategy.DisposeOnLifecycleDestroyed(lifecycleOwner)
        )
        setContent {
            PreviewBar(...)
        }
    }
}
```

> 需要在 `PreviewViewController` 构造函数中接收 `lifecycleOwner: LifecycleOwner` 参数（由 `SignInputIME` 传入 `this`）。

### 2.3 P1 修复：补全 Lifecycle 对称处理

**文件**：`app/src/main/java/com/signinput/ime/SignInputIME.kt`

**修复方案：**

```kotlin
// ✅ 修复 BUG-KB-05：键盘可见时触发 ON_RESUME
override fun onWindowShown() {
    super.onWindowShown()
    lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
}

// ✅ 修复 BUG-KB-05：键盘隐藏时触发 ON_PAUSE
override fun onWindowHidden() {
    super.onWindowHidden()
    lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
}
```

### 2.4 P2 修复：onDestroy 完整生命周期过渡

**文件**：`app/src/main/java/com/signinput/ime/SignInputIME.kt`

**当前代码（L220~232）：**

```kotlin
override fun onDestroy() {
    lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
    ...
}
```

**修复方案（补全过渡步骤）：**

```kotlin
override fun onDestroy() {
    // ✅ 修复 BUG-KB-07：确保完整的生命周期过渡
    lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
    lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
    lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
    ...
}
```

---

## 三、修复优先级与执行顺序

```
第一步（必须）：修复 BUG-KB-01/02/03（P0）
    └─ onCreateInputView() 中添加三行 ViewTree Owner 绑定
    └─ 确认 SignInputIME 实现了 SavedStateRegistryOwner 和 ViewModelStoreOwner

第二步（重要）：修复 BUG-KB-04（P1）
    └─ PreviewViewController.createView() 中设置 ViewCompositionStrategy

第三步（重要）：修复 BUG-KB-05（P1）
    └─ 添加 onWindowShown() / onWindowHidden() 回调

第四步（建议）：修复 BUG-KB-06/07（P2）
    └─ onFinishInput() 和 onDestroy() 补全生命周期事件
```

---

## 四、涉及文件清单

| 文件路径 | 操作 | 对应 Bug |
|---------|------|---------|
| `app/src/main/java/com/signinput/ime/SignInputIME.kt` | 修改 | BUG-KB-01/02/03/05/06/07 |
| `app/src/main/java/com/signinput/ime/ui/preview/PreviewViewController.kt` | 修改 | BUG-KB-04 |

---

## 五、验收标准

### P0 验收（必须全部通过）

- [ ] `onCreateInputView()` 中，返回 rootView 前已调用 `ViewTreeLifecycleOwner.set(rootView, this)`
- [ ] `onCreateInputView()` 中，返回 rootView 前已调用 `ViewTreeSavedStateRegistryOwner.set(rootView, this)`
- [ ] `onCreateInputView()` 中，返回 rootView 前已调用 `ViewTreeViewModelStoreOwner.set(rootView, this)`
- [ ] 项目编译无错误（`./gradlew assembleDebug` 通过）
- [ ] 运行时安装后，点击任意文本框，键盘正常弹出
- [ ] Logcat 无 `IllegalStateException: ViewTreeLifecycleOwner not found` 报错

### P1 验收

- [ ] `PreviewViewController.createView()` 中已设置 `ViewCompositionStrategy.DisposeOnLifecycleDestroyed`
- [ ] `onWindowShown()` 触发 `ON_RESUME`，`onWindowHidden()` 触发 `ON_PAUSE`
- [ ] 键盘反复弹出/收起 10 次后，无内存泄漏（通过 Android Studio Memory Profiler 验证）

### P2 验收

- [ ] `onDestroy()` 触发完整生命周期序列：`ON_PAUSE → ON_STOP → ON_DESTROY`
- [ ] `onFinishInput()` 触发相应 Lifecycle 事件

---

## 六、参考资料

- Bug 报告：`/Users/kang/qoder/echo/docs/BUG_KEYBOARD_NOT_SHOWING.md`
- 源文件：`/Users/kang/qoder/echo/client-android/app/src/main/java/com/signinput/ime/SignInputIME.kt`
- 源文件：`/Users/kang/qoder/echo/client-android/app/src/main/java/com/signinput/ime/ui/preview/PreviewViewController.kt`
- Android 官方文档：[在 IME 中使用 Jetpack Compose](https://developer.android.com/develop/ui/compose/interop/compose-in-views)
- ViewTree API 参考：`androidx.lifecycle.ViewTreeLifecycleOwner`

---

*任务分发人：高级程序员 | 2026-03-15*  
*接收人：frontend-developer（Android）| 请修复完成后回填验收结果*
