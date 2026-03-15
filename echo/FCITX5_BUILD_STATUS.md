# Fcitx5-SignInput 构建状态

## 已完成的工作

### ✅ 代码集成

1. **修改 FcitxInputMethodService.kt**
   - ✅ 添加 Sign-Input 模块导入语句
   - ✅ 添加成员变量（signModeManager, signPreviewView 等）
   - ✅ 在 `onCreate()` 中初始化所有 Sign-Input 模块
   - ✅ 在 `onCreateInputView()` 中添加预览栏到视图层级
   - ✅ 设置 LLM 优化监听器

2. **创建 SignInputConnection.kt**
   - ✅ 包装原有 InputConnection
   - ✅ 实现 `commitText()` 拦截逻辑
   - ✅ 实现 `sendKeyEvent()` 特殊按键处理

3. **更新 AndroidManifest.xml**
   - ✅ 添加 RECORD_AUDIO 权限
   - ✅ 添加 INTERNET 权限

4. **配置文件更新**
   - ✅ 创建 `.env` 文件（包含 DeepSeek API Key 和 VOSK 模型路径）
   - ✅ 配置阿里云 Maven 镜像源

### ✅ 已创建的 Sign-Input 模块

所有核心模块已创建并位于正确位置：

```
app/src/main/java/org/fcitx/fcitx5/android/signinput/
├── ui/SignPreviewView.kt              ✅
├── inputlogic/
│   ├── SignModeManager.kt             ✅
│   └── SignInputInterceptor.kt        ✅
├── asr/ASRManager.kt                  ✅
└── llm/LLMOptimizer.kt                ✅
```

资源文件：
```
app/src/main/res/
├── layout/sign_preview_bar.xml        ✅
└── drawable/ic_sign_mode.xml          ✅
```

## 构建问题

### ❌ 当前错误

**错误类型**: 网络连接问题 - Gradle 无法下载依赖

**错误信息**:
```
Could not resolve com.google.guava:guava:33.5.0-jre.
Could not get resource 'https://repo.maven.apache.org/maven2/com/google/guava/guava/33.5.0-jre/guava-33.5.0-jre.pom'.
Remote host terminated the handshake
```

**原因分析**:
1. TLS 握手失败 - 可能是网络环境问题
2. Maven Central 连接被阻止
3. 需要配置代理或使用国内镜像

### 🔧 已尝试的解决方案

1. ✅ 配置阿里云 Maven 镜像
2. ✅ 创建 local.properties 指定 SDK 路径
3. ❌ 仍然失败 - 镜像配置可能未生效

### 📋 需要的后续步骤

#### 方案 1: 使用 HeliBoard 的 Gradle 缓存

```bash
# 从 HeliBoard 复制 gradle 缓存
cp -r /Users/kang/qoder/echo/heliboard/.gradle /Users/kang/qoder/echo/fcitx5-android/

# 使用离线模式编译
cd /Users/kang/qoder/echo/fcitx5-android
./gradlew assembleDebug --offline
```

#### 方案 2: 修复网络问题

检查系统代理设置，然后运行：

```bash
export GRADLE_OPTS="-Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort=7890 -Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=7890"
./gradlew assembleDebug --no-daemon
```

#### 方案 3: 手动下载依赖

如果特定依赖下载失败，可以手动下载并放入本地 Maven 仓库。

## ASR 模块更新计划

根据用户要求，需要将 ASR 模块从 Android SpeechRecognizer 改为使用 **Vosk** 离线语音识别引擎。

### 待修改的文件

**ASRManager.kt** 需要重写为：

```kotlin
package org.fcitx.fcitx5.android.signinput.asr

import android.content.Context
import org.vosk.*
import java.io.*

class ASRManager(private val context: Context) {
    private var recognizer: Recognizer? = null
    private var model: Model? = null
    
    init {
        // 加载 Vosk 模型 (vosk-model-small-cn-0.22)
        val modelPath = File(context.filesDir, "vosk-model-small-cn-0.22")
        if (!modelPath.exists()) {
            // TODO: 从 assets 或网络下载模型
            throw IllegalStateException("Vosk model not found at $modelPath")
        }
        model = Model(modelPath.absolutePath)
        recognizer = Recognizer(model!!, 16000f)
    }
    
    fun startListening(callback: (String) -> Unit) {
        // 使用 Vosk 进行离线识别
        // ...
    }
}
```

### 需要的额外配置

1. **添加 Vosk 依赖**到 `app/build.gradle.kts`:
   ```kotlin
   implementation('com.alphacephei:vosk-android:0.3.56')
   ```

2. **下载 VOSK 模型**:
   - 从 https://alphacephei.com/vosk/models 下载 `vosk-model-small-cn-0.22.zip`
   - 解压到 `app/src/main/assets/` 目录

3. **添加资产打包配置**:
   ```kotlin
   android {
       sourceSets {
           main {
               assets.srcDirs("src/main/assets")
           }
       }
   }
   ```

## LLM 配置

### DeepSeek API 配置

已在 `.env` 文件中配置：
```
DEEPSEEK_API_KEY=sk-90c578e593bd4735abe93de15e76d6e7
```

**需要在 LLMOptimizer.kt 中使用**:

```kotlin
private const val DEEPSEEK_API_URL = "https://api.deepseek.com/v1/chat/completions"
private const val API_KEY = System.getenv("DEEPSEEK_API_KEY") 
    ?: throw IllegalStateException("DEEPSEEK_API_KEY not set in environment")
```

## 下一步行动

### 立即执行

1. **解决 Gradle 依赖问题**
   - 优先尝试使用 HeliBoard 的 Gradle 缓存
   - 或者配置正确的代理

2. **成功编译后**
   - 验证 APK 生成位置：`app/build/outputs/apk/debug/Fcitx5-debug.apk`
   - 复制到 echo 目录方便访问

### 后续优化

1. **替换 ASR 为 Vosk**
   - 修改 ASRManager.kt
   - 下载并打包 VOSK 模型
   - 测试离线语音识别

2. **配置 DeepSeek API**
   - 在 LLMOptimizer.kt 中使用实际的 API Key
   - 实现中文语序优化调用

3. **功能测试**
   - 安装 APK 到设备
   - 测试所有 Sign-Input 功能

## 关键文件清单

### 已修改的核心文件
- ✅ `FcitxInputMethodService.kt` - 集成 Sign-Input 主入口
- ✅ `SignInputConnection.kt` - 输入拦截器
- ✅ `AndroidManifest.xml` - 添加权限
- ✅ `build.gradle.kts` - 配置镜像源

### 已创建的 Sign-Input 模块
- ✅ `SignPreviewView.kt`
- ✅ `SignModeManager.kt`
- ✅ `SignInputInterceptor.kt`
- ✅ `ASRManager.kt` (待替换为 Vosk)
- ✅ `LLMOptimizer.kt` (待配置 DeepSeek API)

### 配置文件
- ✅ `.env` - API Keys 和模型路径
- ✅ `local.properties` - SDK 路径

---

**最后更新**: 2026-03-15  
**状态**: 代码集成完成，等待解决 Gradle 依赖问题以完成编译
