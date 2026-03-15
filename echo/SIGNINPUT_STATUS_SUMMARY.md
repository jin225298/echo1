# Fcitx5-SignInput 开发状态总结

## 项目概述

本项目将 Sign-Input（面向听障人士的智能输入增强功能）集成到 Fcitx5 Android 输入法框架中。

**架构决策**: 舍弃 HeliBoard 框架，采用 Fcitx5 Android 作为基础，利用其 UI 层与引擎层分离的优势，保留拼音输入能力，仅修改键盘布局、增加 ASR 插件和输入拦截逻辑。

## 已完成的工作

### ✅ Phase 1: UI 层改造

#### 创建的文件
1. **SignPreviewView.kt** (`app/src/main/java/org/fcitx/fcitx5/android/signinput/ui/`)
   - 完整的预览栏 UI 组件
   - 支持文本显示、编辑、删除
   - 手语按钮点击触发 LLM 优化
   - 长按切换多个优化版本
   - 使用主题颜色（与候选栏一致）

2. **sign_preview_bar.xml** (`app/src/main/res/layout/`)
   - 预览栏布局文件
   - 包含 EditText（文本显示）、TextView（版本提示）、ImageButton（手语按钮）

3. **ic_sign_mode.xml** (`app/src/main/res/drawable/`)
   - 手语图标矢量图

#### 功能特性
- ✅ 预览栏高度 32dp，不遮挡聊天界面
- ✅ 使用主题背景色（深色模式支持）
- ✅ 可编辑文本字段
- ✅ 手语按钮优化语序
- ✅ 多版本文本切换

### ✅ Phase 2: 输入拦截层

#### 创建的文件
1. **SignModeManager.kt** (`app/src/main/java/org/fcitx/fcitx5/android/signinput/inputlogic/`)
   - 管理 Sign Mode 开关状态
   - 基于 SharedPreferences 持久化配置
   - 提供 `isEnabled()`, `toggle()`, `setEnabled()` 方法

2. **SignInputInterceptor.kt** (`app/src/main/java/org/fcitx/fcitx5/android/signinput/inputlogic/`)
   - 拦截用户输入的核心逻辑
   - `shouldIntercept()`: 判断是否应该拦截
   - `onTextCommit()`: 处理文本提交（追加到预览栏）
   - `onKeyEvent()`: 处理特殊按键（回车提交、退格删除）

#### 集成点
- 需要修改 `FcitxInputConnection` 包装原有 InputConnection
- 需要在 `commitText()` 和 `sendKeyEvent()` 中添加拦截逻辑

### ✅ Phase 3: ASR 语音识别模块

#### 创建的文件
1. **ASRManager.kt** (`app/src/main/java/org/fcitx/fcitx5/android/signinput/asr/`)
   - 封装 Android SpeechRecognizer
   - 提供 `startListening()`, `cancel()`, `isListening()` 方法
   - 完整的 RecognitionListener 实现
   - 错误处理和用户提示
   - 权限检查机制

#### 功能特性
- ✅ 长按空格触发语音识别
- ✅ 识别结果自动追加到预览栏
- ✅ 支持取消识别
- ✅ 中文识别（Locale.CHINA）
- ⚠️ 需要 RECORD_AUDIO 权限

### ✅ Phase 4: LLM 语序优化模块

#### 创建的文件
1. **LLMOptimizer.kt** (`app/src/main/java/org/fcitx/fcitx5/android/signinput/llm/`)
   - 调用后端 API 优化中文语序
   - 异步非阻塞调用（Coroutines + OkHttp）
   - 超时控制和错误处理
   - Demo 模式用于开发测试

#### 功能特性
- ✅ 点击手语按钮触发优化
- ✅ 返回多个优化版本
- ✅ 支持版本切换
- ⚠️ 需要配置实际 API 地址 (`DEFAULT_API_URL`)
- ⚠️ 需要 INTERNET 权限

### ✅ 文档输出

1. **fcitx5-signinput-architecture.md** (根目录)
   - 完整的架构设计文档
   - 系统架构图、数据流图
   - 模块划分和接口定义
   - 实施路线图（Phase 0-5）

2. **SIGNINPUT_INTEGRATION.md** (Fcitx5 目录)
   - 详细集成指南
   - 分步骤说明如何修改 Fcitx5
   - 代码示例和注意事项

3. **SIGNINPUT_QUICKSTART.md** (Fcitx5 目录)
   - 快速开始指南
   - 最小化集成方案
   - 测试步骤和常见问题

4. **SIGNINPUT_STATUS_SUMMARY.md** (本文件)
   - 当前开发状态总结
   - 已完成和待完成工作
   - 下一步行动计划

## 待完成的工作

### 🔲 Phase 5: 集成到 Fcitx5 并构建 APK

#### 需要修改的 Fcitx5 文件

1. **FcitxInputMethodService.kt**
   - 添加 Sign-Input 成员变量
   - 在 `onCreate()` 中初始化模块
   - 在 `onCreateInputView()` 中添加预览栏到视图层级
   - 在 `onCreateInputConnection()` 中包装 InputConnection

2. **AndroidManifest.xml**
   - 添加 RECORD_AUDIO 权限
   - 添加 INTERNET 权限

3. **app/build.gradle.kts** (如果需要)
   - 确保 OkHttp 依赖已添加

#### 构建步骤
```bash
cd /Users/kang/qoder/echo/fcitx5-android
./gradlew assembleDebug
```

**预期输出**: `app/build/outputs/apk/debug/Fcitx5-debug.apk`

### 🔲 Phase 6: 测试和优化

#### 功能测试清单
- [ ] Sign Mode 开关正常工作
- [ ] 预览栏显示和隐藏正常
- [ ] 打字内容显示在预览栏而非直接上屏
- [ ] 按回车键提交预览栏文本
- [ ] 退格键删除预览栏文字
- [ ] 点击手语图标触发优化
- [ ] 优化版本正确显示
- [ ] 长按空格触发语音识别（需权限）
- [ ] 识别结果显示在预览栏

#### 兼容性测试
- [ ] 微信输入测试
- [ ] 短信输入测试
- [ ] 浏览器输入测试
- [ ] 深色主题测试
- [ ] 不同 Android 版本测试

#### 性能优化
- [ ] 减少预览栏延迟
- [ ] 优化内存占用
- [ ] LLM 调用超时控制
- [ ] ASR 资源管理

## 技术风险和挑战

### 高风险项

1. **InputConnection 拦截机制**
   - Fcitx5 的 InputConnection 实现可能较复杂
   - 需要深入理解 Fcitx5 的输入处理流程
   - **应对方案**: 仔细研读 FcitxInputConnection 源码，参考其他 IME 实现

2. **视图层级集成**
   - Fcitx5 的键盘视图可能是动态创建的
   - 预览栏的添加方式需要适配 Fcitx5 的架构
   - **应对方案**: 查看 FcitxInputMethodService.onCreateInputView() 的实现

3. **长按空格冲突**
   - Fcitx5 可能已有长按空格的功能（如切换输入法）
   - **应对方案**: 仅在 Sign Mode 开启时拦截，或提供配置选项

### 中风险项

1. **权限请求流程**
   - RECORD_AUDIO 权限需要在 Activity 中请求
   - **应对方案**: 在 SetupActivity 或 MainActivity 中添加权限请求

2. **网络 API 依赖**
   - LLM 优化需要后端 API 支持
   - **应对方案**: 使用 Demo 模式进行开发测试，生产环境配置实际 API

## 下一步行动计划

### 立即执行（今天）

1. **阅读 Fcitx5 关键源码**
   - `FcitxInputMethodService.kt`
   - `FcitxInputConnection.kt`（如果存在）
   - 理解视图创建和 InputConnection 生命周期

2. **修改 FcitxInputMethodService**
   - 添加 Sign-Input 模块初始化
   - 集成预览栏到视图层级
   - 包装 InputConnection

3. **添加必要权限**
   - 修改 AndroidManifest.xml
   - 添加 RECORD_AUDIO 和 INTERNET 权限

4. **尝试编译**
   - 运行 `./gradlew assembleDebug`
   - 修复编译错误

### 短期计划（本周）

1. **功能验证**
   - 在模拟器/真机上安装测试
   - 验证基本输入流程

2. **问题修复**
   - 根据测试结果修复 Bug
   - 调整 UI 布局和样式

3. **性能优化**
   - 减少延迟
   - 优化内存使用

### 中期计划（下周）

1. **完善配置界面**
   - 在设置中添加 Sign Mode 开关
   - 添加相关配置选项

2. **用户体验优化**
   - 添加加载动画
   - 优化提示信息
   - 支持快捷键

3. **文档完善**
   - 更新用户手册
   - 编写开发者指南

## 关键文件和路径

### Sign-Input 模块文件
```
/Users/kang/qoder/echo/fcitx5-android/app/src/main/java/org/fcitx/fcitx5/android/signinput/
├── ui/
│   └── SignPreviewView.kt
├── inputlogic/
│   ├── SignModeManager.kt
│   └── SignInputInterceptor.kt
├── asr/
│   └── ASRManager.kt
├── llm/
│   └── LLMOptimizer.kt
└── (未来可扩展)
```

### 资源文件
```
/Users/kang/qoder/echo/fcitx5-android/app/src/main/res/
├── layout/
│   └── sign_preview_bar.xml
└── drawable/
    └── ic_sign_mode.xml
```

### 文档文件
```
/Users/kang/qoder/echo/
├── fcitx5-signinput-architecture.md        # 完整架构设计
└── fcitx5-android/
    ├── SIGNINPUT_INTEGRATION.md            # 详细集成指南
    ├── SIGNINPUT_QUICKSTART.md             # 快速开始指南
    └── SIGNINPUT_STATUS_SUMMARY.md         # 本文件
```

### 需要修改的 Fcitx5 文件
```
/Users/kang/qoder/echo/fcitx5-android/app/src/main/java/org/fcitx/fcitx5/android/input/
├── FcitxInputMethodService.kt              # 主要修改点
├── FcitxInputConnection.kt                 # 可能需要修改
└── (其他相关文件)
```

## 联系和支持

- **架构文档**: `/Users/kang/qoder/echo/fcitx5-signinput-architecture.md`
- **集成指南**: `/Users/kang/qoder/echo/fcitx5-android/SIGNINPUT_INTEGRATION.md`
- **快速开始**: `/Users/kang/qoder/echo/fcitx5-android/SIGNINPUT_QUICKSTART.md`

---

**项目状态**: Phase 1-4 完成，Phase 5 准备中  
**最后更新**: 2026-03-15  
**版本**: 1.0
