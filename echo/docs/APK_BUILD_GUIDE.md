# Sign-Input APK 构建指南

**文档版本**：v1.0  
**更新日期**：2026-03-15  
**构建状态**：✅ 成功

---

## 1. 环境要求

### 1.1 必需工具

| 工具 | 版本要求 | 检查命令 |
|------|---------|---------|
| Java | 17+ | `java -version` |
| Android SDK | API 34+ | `echo $ANDROID_HOME` |
| Gradle | 8.6+ | `gradle --version` |

### 1.2 环境变量配置

```bash
# macOS/Linux - 添加到 ~/.zshrc 或 ~/.bash_profile
export JAVA_HOME=$(/usr/libexec/java_home -v 17)
export ANDROID_HOME=$HOME/Library/Android/sdk
export ANDROID_SDK_ROOT=$ANDROID_HOME
export PATH=$PATH:$ANDROID_HOME/emulator
export PATH=$PATH:$ANDROID_HOME/platform-tools
export PATH=$PATH:$ANDROID_HOME/cmdline-tools/latest/bin

# 生效
source ~/.zshrc
```

### 1.3 安装工具（如未安装）

```bash
# 安装 SDKMAN（Java/Gradle 版本管理器）
curl -s "https://get.sdkman.io" | bash
source "$HOME/.sdkman/bin/sdkman-init.sh"

# 安装 Java 17
sdk install java 17.0.18-tem

# 安装 Gradle 8.6
sdk install gradle 8.6

# 安装 Android SDK 命令行工具
brew install android-commandlinetools

# 安装 Android SDK 组件
sdkmanager "platforms;android-36"
sdkmanager "build-tools;36.0.0"
```

---

## 2. 项目配置

### 2.1 Gradle 版本配置

**gradle/wrapper/gradle-wrapper.properties**:
```properties
distributionBase=GRADLE_USER_HOME
distributionPath=wrapper/dists
distributionUrl=https\://services.gradle.org/distributions/gradle-8.6-bin.zip
networkTimeout=10000
validateDistributionUrl=true
zipStoreBase=GRADLE_USER_HOME
zipStorePath=wrapper/dists
```

### 2.2 国内镜像源配置（解决网络问题）

**settings.gradle.kts**:
```kotlin
pluginManagement {
    repositories {
        maven { url = uri("https://maven.aliyun.com/repository/gradle-plugin") }
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        maven { url = uri("https://maven.aliyun.com/repository/public") }
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        maven { url = uri("https://maven.aliyun.com/repository/public") }
        google()
        mavenCentral()
    }
}

rootProject.name = "SignInput"
include(":app")
```

### 2.3 版本目录配置

**gradle/libs.versions.toml**:
```toml
[versions]
agp = "8.4.2"
kotlin = "2.0.21"
ksp = "2.0.21-1.0.27"
room = "2.6.1"

[plugins]
android-application = { id = "com.android.application", version.ref = "agp" }
kotlin-android = { id = "org.jetbrains.kotlin.android", version.ref = "kotlin" }
kotlin-compose = { id = "org.jetbrains.kotlin.plugin.compose", version.ref = "kotlin" }
ksp = { id = "com.google.devtools.ksp", version.ref = "ksp" }
```

### 2.4 应用图标配置

需要创建以下资源文件：

**app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml**:
```xml
<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/ic_launcher_background"/>
    <foreground android:drawable="@drawable/ic_launcher_foreground"/>
</adaptive-icon>
```

**app/src/main/res/drawable/ic_launcher_foreground.xml**:
```xml
<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <path android:fillColor="#2196F3" android:pathData="M0,0h108v108h-108z"/>
    <path android:fillColor="#FFFFFF" android:pathData="M54,20c-18,0..."/>
</vector>
```

**app/src/main/res/values/colors.xml**:
```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <color name="ic_launcher_background">#2196F3</color>
</resources>
```

---

## 3. 构建命令

### 3.1 Debug APK 构建

```bash
# 进入项目目录
cd /Users/kang/qoder/echo/client-android

# 方式一：使用 Gradle Wrapper（推荐）
./gradlew assembleDebug

# 方式二：使用系统 Gradle
gradle assembleDebug --no-daemon
```

### 3.2 Release APK 构建

```bash
# 需要配置证书指纹环境变量
export CERT_FINGERPRINT_PRIMARY="sha256/YOUR_PRIMARY_FINGERPRINT"
export CERT_FINGERPRINT_BACKUP="sha256/YOUR_BACKUP_FINGERPRINT"

# 构建 Release APK
./gradlew assembleRelease
```

### 3.3 清理构建缓存

```bash
./gradlew clean
```

---

## 4. 构建问题与解决方案

### 4.1 问题：Gradle 版本不兼容

**错误信息**:
```
Minimum supported Gradle version is 8.6. Current version is 8.4.
```

**解决方案**:
```bash
# 安装 Gradle 8.6
sdk install gradle 8.6

# 或修改 gradle-wrapper.properties
distributionUrl=https\://services.gradle.org/distributions/gradle-8.6-bin.zip
```

### 4.2 问题：Kotlin Compose 插件未找到

**错误信息**:
```
Plugin [id: 'org.jetbrains.kotlin.plugin.compose', version: '1.9.24'] was not found
```

**解决方案**: 升级 Kotlin 到 2.0+
```toml
# gradle/libs.versions.toml
kotlin = "2.0.21"
ksp = "2.0.21-1.0.27"
```

### 4.3 问题：网络连接失败

**错误信息**:
```
Could not GET 'https://repo.maven.apache.org/...'
Remote host terminated the handshake
```

**解决方案**: 配置国内镜像源（见 2.2 节）

### 4.4 问题：应用图标资源未找到

**错误信息**:
```
error: resource mipmap/ic_launcher not found.
```

**解决方案**: 创建应用图标资源文件（见 2.4 节）

### 4.5 问题：SQLCipher 依赖解析失败

**错误信息**:
```
Could not find net.zetetic:sqlcipher-android:4.5.7
Unresolved reference 'SupportFactory'
```

**临时解决方案**: MVP 阶段禁用 SQLCipher，使用普通 SQLite

```kotlin
// app/build.gradle.kts
// Room
implementation(libs.androidx.room.runtime)
implementation(libs.androidx.room.ktx)
ksp(libs.androidx.room.compiler)
// SQLCipher - temporarily disabled for MVP build
// implementation(libs.sqlcipher.android)
```

```kotlin
// SignInputDatabase.kt - 移除 SQLCipher 相关代码
companion object {
    fun getInstance(context: Context): SignInputDatabase {
        return Room.databaseBuilder(...)
            .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
            .build()
    }
}
```

### 4.6 问题：Handler.postDelayed 参数顺序错误

**错误信息**:
```
Argument type mismatch: actual type is 'java.lang.Object', but 'java.lang.Runnable' was expected.
```

**解决方案**: 修正参数顺序
```kotlin
// 错误写法
mainHandler.postDelayed(DEBOUNCE_TOKEN, OPTIMIZE_DEBOUNCE_MS) {
    triggerOptimize(version)
}

// 正确写法
mainHandler.postDelayed({
    triggerOptimize(version)
}, OPTIMIZE_DEBOUNCE_MS)
```

---

## 5. APK 输出

### 5.1 输出路径

```
client-android/app/build/outputs/apk/
├── debug/
│   └── app-debug.apk          # Debug 版本
└── release/
    └── app-release.apk        # Release 版本（签名后）
```

### 5.2 复制到项目根目录

```bash
cp app/build/outputs/apk/debug/app-debug.apk ../signinput-debug.apk
```

### 5.3 APK 信息

| 属性 | 值 |
|------|-----|
| 文件名 | signinput-debug.apk |
| 大小 | ~15 MB |
| 包名 | com.signinput.ime.debug |
| 最低SDK | Android 7.0 (API 24) |
| 目标SDK | Android 14 (API 36) |

---

## 6. 安装与测试

### 6.1 ADB 安装

```bash
# 检查连接设备
adb devices

# 安装 APK
adb install signinput-debug.apk

# 强制覆盖安装
adb install -r signinput-debug.apk
```

### 6.2 手动安装

1. 将 APK 传输到 Android 手机
2. 点击 APK 文件
3. 允许"安装未知来源应用"
4. 完成安装

### 6.3 启用输入法

1. 设置 → 系统 → 语言和输入法 → 虚拟键盘
2. 添加键盘 → 选择 "Sign Input"
3. 在任意输入框长按 → 切换输入法

---

## 7. 后续优化

### 7.1 重新启用 SQLCipher

正式发布前需要重新启用数据库加密：

1. 添加 SQLCipher 仓库：
```kotlin
// settings.gradle.kts
maven { url = uri("https://repo.repsy.io/mvn/net-zetetic/java") }
```

2. 取消注释依赖：
```kotlin
implementation(libs.sqlcipher.android)
```

3. 恢复加密数据库代码

### 7.2 Release 签名配置

```bash
# 生成签名密钥
keytool -genkey -v -keystore signinput.keystore \
  -alias signinput \
  -keyalg RSA -keysize 2048 -validity 10000

# 配置环境变量
export KEYSTORE_PASSWORD=your_password
export KEY_ALIAS=signinput
export KEY_PASSWORD=your_key_password
```

### 7.3 证书固定配置

```bash
# 获取服务器证书指纹
openssl x509 -noout -fingerprint -sha256 -in your_cert.pem

# 设置环境变量
export CERT_FINGERPRINT_PRIMARY="sha256/ABCD..."
export CERT_FINGERPRINT_BACKUP="sha256/EFGH..."
```

---

## 8. 完整构建流程总结

```bash
# 1. 确保环境正确
source "$HOME/.sdkman/bin/sdkman-init.sh"
export ANDROID_HOME=~/Library/Android/sdk
export ANDROID_SDK_ROOT=~/Library/Android/sdk

# 2. 进入项目目录
cd /Users/kang/qoder/echo/client-android

# 3. 清理（可选）
gradle clean

# 4. 构建 Debug APK
gradle assembleDebug --no-daemon

# 5. 检查输出
ls -la app/build/outputs/apk/debug/app-debug.apk

# 6. 复制到项目根目录
cp app/build/outputs/apk/debug/app-debug.apk ../signinput-debug.apk

# 7. 安装测试
adb install ../signinput-debug.apk
```

---

## 9. 参考链接

- [Android Gradle Plugin 版本说明](https://developer.android.com/build/releases/gradle-plugin)
- [Kotlin 版本兼容性](https://kotlinlang.org/docs/gradle-configure-project.html)
- [SQLCipher Android](https://www.zetetic.net/sqlcipher/sqlcipher-android/)
- [阿里云 Maven 镜像](https://developer.aliyun.com/mvn/guide)

---

*文档生成时间：2026-03-15*
