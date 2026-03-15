# Sign-Input APK 打包指南

## 当前环境状态

```
❌ Java Runtime: 未安装
❌ Android SDK: 未安装
❌ Gradle: 未安装
❌ Docker: 未安装
```

**结论**：当前环境缺少必要的构建工具，无法直接打包APK。请选择以下方案之一。

---

## 方案一：本地环境打包（推荐）

### 1. 安装必要工具

#### macOS
```bash
# 安装 Homebrew（如未安装）
/bin/bash -c "$(curl -fsSL https://raw.githubusercontent.com/Homebrew/install/HEAD/install.sh)"

# 安装 Java 17
brew install openjdk@17
sudo ln -sfn /usr/local/opt/openjdk@17/libexec/openjdk.jdk /Library/Java/JavaVirtualMachines/openjdk-17.jdk

# 安装 Android SDK 命令行工具
brew install android-commandlinetools

# 或安装 Android Studio（推荐，包含完整SDK）
brew install --cask android-studio
```

#### 配置环境变量
```bash
# 添加到 ~/.zshrc 或 ~/.bash_profile
export JAVA_HOME=$(/usr/libexec/java_home -v 17)
export ANDROID_HOME=$HOME/Library/Android/sdk
export PATH=$PATH:$ANDROID_HOME/emulator
export PATH=$PATH:$ANDROID_HOME/platform-tools
export PATH=$PATH:$ANDROID_HOME/cmdline-tools/latest/bin

# 生效
source ~/.zshrc
```

#### 安装 Android SDK 组件
```bash
sdkmanager "platforms;android-34"
sdkmanager "build-tools;34.0.0"
sdkmanager "cmdline-tools;latest"
```

### 2. 打包 APK

```bash
cd /Users/kang/qoder/echo/client-android

# 下载 Gradle Wrapper（首次）
./gradlew --version

# 打包 Debug APK
./gradlew assembleDebug

# 打包 Release APK（需要签名）
./gradlew assembleRelease
```

### 3. APK 输出位置

```
app/build/outputs/apk/
├── debug/
│   └── app-debug.apk          # Debug 版本
└── release/
    └── app-release.apk        # Release 版本（签名后）
```

---

## 方案二：Docker 打包

### 1. 安装 Docker Desktop
```bash
brew install --cask docker
```

### 2. 使用 Docker 打包
```bash
cd /Users/kang/qoder/echo/client-android

# 构建 Docker 镜像
docker build -t signinput-builder .

# 运行打包
docker run --rm -v $(pwd)/app/build/outputs:/outputs signinput-builder
```

### 3. Dockerfile（已创建在项目根目录）

---

## 方案三：GitHub Actions CI/CD

项目已包含 `.github/workflows/build.yml`，推送代码后自动构建：

```yaml
name: Build APK

on:
  push:
    branches: [ main, develop ]
  pull_request:
    branches: [ main ]

jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      
      - name: Set up JDK 17
        uses: actions/setup-java@v4
        with:
          java-version: '17'
          distribution: 'temurin'
          
      - name: Setup Android SDK
        uses: android-actions/setup-android@v3
        
      - name: Grant execute permission for gradlew
        run: chmod +x gradlew
        
      - name: Build Debug APK
        run: ./gradlew assembleDebug
        
      - name: Upload APK
        uses: actions/upload-artifact@v4
        with:
          name: app-debug
          path: app/build/outputs/apk/debug/app-debug.apk
```

---

## Release APK 签名配置

### 1. 生成签名密钥

```bash
keytool -genkey -v -keystore signinput.keystore \
  -alias signinput \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -storepass YOUR_STORE_PASSWORD \
  -keypass YOUR_KEY_PASSWORD
```

### 2. 配置签名信息

在 `app/build.gradle.kts` 中添加：

```kotlin
android {
    signingConfigs {
        create("release") {
            storeFile = file("../signinput.keystore")
            storePassword = "YOUR_STORE_PASSWORD"
            keyAlias = "signinput"
            keyPassword = "YOUR_KEY_PASSWORD"
        }
    }
    
    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("release")
        }
    }
}
```

### 3. 环境变量配置（推荐）

**不要**将密码硬编码到代码中，使用环境变量：

```kotlin
android {
    signingConfigs {
        create("release") {
            storeFile = file(System.getenv("KEYSTORE_FILE") ?: "../signinput.keystore")
            storePassword = System.getenv("KEYSTORE_PASSWORD")
            keyAlias = System.getenv("KEY_ALIAS") ?: "signinput"
            keyPassword = System.getenv("KEY_PASSWORD")
        }
    }
}
```

---

## 发布前检查清单

- [ ] 配置真实服务器证书指纹（`CERT_FINGERPRINT_PRIMARY`）
- [ ] 配置 BFF 环境变量（`JWT_SECRET` ≥ 32字符等）
- [ ] 生成 Release 签名密钥
- [ ] 配置 Sentry DSN（错误监控）
- [ ] 测试 Release APK 在真机上运行

---

## 快速命令参考

| 命令 | 说明 |
|------|------|
| `./gradlew assembleDebug` | 构建 Debug APK |
| `./gradlew assembleRelease` | 构建 Release APK |
| `./gradlew clean` | 清理构建缓存 |
| `./gradlew lint` | 代码检查 |
| `./gradlew test` | 运行单元测试 |
| `./gradlew installDebug` | 安装到连接的设备 |

---

## 当前项目结构

```
client-android/
├── app/
│   ├── src/main/
│   │   ├── java/com/signinput/ime/
│   │   │   ├── SignInputIME.kt
│   │   │   ├── core/
│   │   │   ├── ui/
│   │   │   ├── data/
│   │   │   └── security/
│   │   ├── res/
│   │   └── AndroidManifest.xml
│   └── build.gradle.kts
├── gradle/wrapper/
│   └── gradle-wrapper.properties
├── build.gradle.kts
├── settings.gradle.kts
├── gradlew
└── gradlew.bat
```

---

## 联系支持

如遇到打包问题，请检查：
1. Java 版本是否为 17+
2. Android SDK 是否正确配置
3. 环境变量是否生效
4. 网络是否可访问 Maven 仓库

---

*文档更新时间：2026-03-14*
