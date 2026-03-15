#!/bin/bash

# Sign-Input APK 打包脚本
# 使用方法: ./build-apk.sh [debug|release]

set -e

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
PROJECT_DIR="$SCRIPT_DIR/client-android"
BUILD_TYPE="${1:-debug}"

echo "========================================"
echo "  Sign-Input APK 打包脚本"
echo "========================================"
echo ""

# 检查 Java
check_java() {
    if ! command -v java &> /dev/null; then
        echo "❌ Java 未安装"
        echo ""
        echo "请安装 Java 17:"
        echo "  macOS: brew install openjdk@17"
        echo "  Ubuntu: sudo apt install openjdk-17-jdk"
        exit 1
    fi
    
    JAVA_VERSION=$(java -version 2>&1 | head -1 | cut -d'"' -f2 | cut -d'.' -f1)
    if [ "$JAVA_VERSION" -lt 17 ]; then
        echo "❌ Java 版本过低 (当前: $JAVA_VERSION)，需要 Java 17+"
        exit 1
    fi
    
    echo "✅ Java $(java -version 2>&1 | head -1)"
}

# 检查 Android SDK
check_android_sdk() {
    if [ -z "$ANDROID_HOME" ] && [ -z "$ANDROID_SDK_ROOT" ]; then
        echo "❌ ANDROID_HOME 未设置"
        echo ""
        echo "请设置环境变量:"
        echo "  export ANDROID_HOME=\$HOME/Library/Android/sdk  # macOS"
        echo "  export ANDROID_HOME=\$HOME/Android/Sdk          # Linux"
        exit 1
    fi
    
    SDK_PATH="${ANDROID_HOME:-$ANDROID_SDK_ROOT}"
    
    if [ ! -d "$SDK_PATH" ]; then
        echo "❌ Android SDK 目录不存在: $SDK_PATH"
        echo ""
        echo "请安装 Android SDK:"
        echo "  macOS: brew install android-commandlinetools"
        echo "  或安装 Android Studio: brew install --cask android-studio"
        exit 1
    fi
    
    echo "✅ Android SDK: $SDK_PATH"
}

# 检查 Gradle Wrapper
check_gradle_wrapper() {
    cd "$PROJECT_DIR"
    
    if [ ! -f "gradle/wrapper/gradle-wrapper.jar" ]; then
        echo "⚠️  Gradle Wrapper JAR 不存在，正在下载..."
        
        # 尝试使用 gradle 命令生成 wrapper
        if command -v gradle &> /dev/null; then
            gradle wrapper --gradle-version 8.4
        else
            echo "❌ 无法下载 Gradle Wrapper"
            echo "请手动下载或安装 Gradle: brew install gradle"
            exit 1
        fi
    fi
    
    chmod +x gradlew
    echo "✅ Gradle Wrapper 就绪"
}

# 构建 APK
build_apk() {
    cd "$PROJECT_DIR"
    
    echo ""
    echo "========================================"
    echo "  开始构建 $BUILD_TYPE APK..."
    echo "========================================"
    echo ""
    
    if [ "$BUILD_TYPE" = "release" ]; then
        # 检查签名配置
        if [ ! -f "signinput.keystore" ]; then
            echo "⚠️  签名密钥不存在，正在生成..."
            keytool -genkey -v -keystore signinput.keystore \
                -alias signinput \
                -keyalg RSA -keysize 2048 -validity 10000 \
                -storepass "${KEYSTORE_PASSWORD:-signinput123}" \
                -keypass "${KEY_PASSWORD:-signinput123}" \
                -dname "CN=SignInput, OU=Dev, O=SignInput, L=Beijing, ST=Beijing, C=CN"
        fi
        
        ./gradlew assembleRelease --no-daemon
        APK_PATH="app/build/outputs/apk/release/app-release.apk"
    else
        ./gradlew assembleDebug --no-daemon
        APK_PATH="app/build/outputs/apk/debug/app-debug.apk"
    fi
    
    if [ -f "$APK_PATH" ]; then
        APK_SIZE=$(du -h "$APK_PATH" | cut -f1)
        echo ""
        echo "========================================"
        echo "  ✅ 构建成功!"
        echo "========================================"
        echo ""
        echo "APK 位置: $PROJECT_DIR/$APK_PATH"
        echo "APK 大小: $APK_SIZE"
        echo ""
        
        # 复制到项目根目录
        cp "$APK_PATH" "$SCRIPT_DIR/signinput-$BUILD_TYPE.apk"
        echo "已复制到: $SCRIPT_DIR/signinput-$BUILD_TYPE.apk"
    else
        echo "❌ 构建失败，APK 文件未生成"
        exit 1
    fi
}

# 主流程
main() {
    echo "检查构建环境..."
    echo ""
    
    check_java
    check_android_sdk
    check_gradle_wrapper
    build_apk
}

main "$@"
