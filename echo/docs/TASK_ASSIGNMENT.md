# 任务分配清单（第二轮修复）

> 来源：第二轮代码审查（CODE_REVIEW R2）+ 产品测试（PRODUCT_TEST R2）
> 分配日期：2026-03-14
> 负责人：高级程序员

---

## 任务总览

| 任务 ID | 来源 | 严重程度 | 模块 | 负责人 | 优先级 |
|---------|------|---------|------|--------|--------|
| FIX-01 | C-01 | 高 | Android 客户端 | frontend-developer | P0 |
| FIX-02 | NEW-02 | 高 | Android 客户端 | frontend-developer | P0 |
| FIX-03 | BUG-005 | 高 | Android 客户端 | frontend-developer | P0 |
| FIX-04 | BUG-006 | 中 | Android 客户端 | frontend-developer | P1 |
| FIX-05 | C-02 | 高 | BFF 后端 | backend-developer | P0 |
| FIX-06 | BUG-004 | 中 | Android 客户端 + BFF 后端 | frontend-developer + backend-developer | P1 |

---

## 一、前端任务清单（Android 客户端）

---

### FIX-01：修复 SQLCipher 密钥 String 中转安全漏洞（C-01）

**优先级：P0 — 必须优先完成**

#### 问题描述

SQLCipher passphrase 在传入 `SupportFactory` 之前，通过 `String(passphrase).toCharArray()` 进行了不安全的中转。

`String` 对象在 JVM 中是不可变的、被 JVM 字符串常量池管理，**无法手动从内存中清除**，攻击者通过内存 dump 可能读取到明文密钥。

#### 问题位置

```
client-android/app/src/main/java/com/signinput/ime/data/local/SignInputDatabase.kt
第 63-66 行
```

**当前代码（有问题）：**
```kotlin
private fun buildDatabase(context: Context, passphrase: ByteArray): SignInputDatabase {
    val factory = SupportFactory(SQLiteDatabase.getBytes(
        String(passphrase).toCharArray()   // ❌ 经过 String 中转，内存不安全
    ))
```

#### 修复方案

**方案一（推荐）：直接传入 ByteArray（SQLCipher Android 4.x 支持）**

`net.sqlcipher.database.SupportFactory` 的构造函数直接接受 `ByteArray` 作为 passphrase，**无需经过 String 中转**：

```kotlin
private fun buildDatabase(context: Context, passphrase: ByteArray): SignInputDatabase {
    // ✅ 直接传入 ByteArray，不产生 String 中间对象
    val factory = SupportFactory(passphrase)
    return Room.databaseBuilder(...)
        .openHelperFactory(factory)
        .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
        .build()
}
```

**方案二（备选）：若 SupportFactory 仅支持 CharArray，则手动转换并清零**

```kotlin
private fun buildDatabase(context: Context, passphrase: ByteArray): SignInputDatabase {
    // ByteArray → CharArray，不经过 String
    val charPassphrase = CharArray(passphrase.size) { passphrase[it].toInt().toChar() }
    return try {
        val factory = SupportFactory(SQLiteDatabase.getBytes(charPassphrase))
        Room.databaseBuilder(...)
            .openHelperFactory(factory)
            .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
            .build()
    } finally {
        // ✅ 使用后立即清零，减少内存暴露窗口
        charPassphrase.fill('\u0000')
    }
}
```

#### 验收标准

- [ ] `SignInputDatabase.buildDatabase()` 中不再出现 `String(passphrase)` 转换
- [ ] 单元测试：验证数据库可正常打开（passphrase 传递正确）
- [ ] 代码注释说明为何避免 String 中转

---

### FIX-02：Release 构建证书指纹安全处理（NEW-02）

**优先级：P0 — 必须优先完成**

#### 问题描述

Release 构建时，若 CI/CD 环境变量 `CERT_FINGERPRINT_PRIMARY` / `CERT_FINGERPRINT_BACKUP` 未配置，`build.gradle.kts` 当前使用了占位值：

```
sha256/AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=
sha256/BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=
```

这些占位值以 `sha256/` 开头，可以通过 `CertificatePinner.kt` 中的 `require` 格式校验，**但与真实证书完全不匹配**，导致 Release 构建的所有 HTTPS 请求均以 `SSLPeerUnverifiedException` 失败，应用无法联网。

更危险的是：开发者可能误以为构建成功（编译无报错），将不可用的 Release 包发布出去。

#### 问题位置

```
client-android/app/build.gradle.kts
第 56-62 行

client-android/app/src/main/java/com/signinput/ime/security/CertificatePinner.kt
第 47-57 行（require 校验仅验证格式，未验证是否为占位值）
```

**当前代码（有问题）：**
```kotlin
// build.gradle.kts 第 56-62 行
buildConfigField("String", "CERT_FINGERPRINT_PRIMARY",
    "\"${System.getenv("CERT_FINGERPRINT_PRIMARY") ?: "sha256/AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="}\"")
buildConfigField("String", "CERT_FINGERPRINT_BACKUP",
    "\"${System.getenv("CERT_FINGERPRINT_BACKUP") ?: "sha256/BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB="}\"")
```

#### 修复方案

**第一步：`build.gradle.kts` — 环境变量缺失时 Release 构建直接报错**

```kotlin
// build.gradle.kts，release buildType 中
release {
    // ... 其他配置不变 ...

    // 证书指纹：Release 构建必须从环境变量读取，不允许使用占位值
    val certPrimary = System.getenv("CERT_FINGERPRINT_PRIMARY")
        ?: throw GradleException(
            "Release 构建失败：环境变量 CERT_FINGERPRINT_PRIMARY 未设置。\n" +
            "请在 CI/CD 中配置，或本地 export CERT_FINGERPRINT_PRIMARY=sha256/... 后重试。\n" +
            "获取指纹命令：openssl x509 -noout -fingerprint -sha256 -in your_cert.pem"
        )
    val certBackup = System.getenv("CERT_FINGERPRINT_BACKUP")
        ?: throw GradleException(
            "Release 构建失败：环境变量 CERT_FINGERPRINT_BACKUP 未设置。\n" +
            "请在 CI/CD 中配置备用证书指纹（证书轮换时使用）。"
        )

    buildConfigField("String", "CERT_FINGERPRINT_PRIMARY", "\"$certPrimary\"")
    buildConfigField("String", "CERT_FINGERPRINT_BACKUP", "\"$certBackup\"")
}
```

**第二步：`CertificatePinner.kt` — `buildOkHttpPinner()` 增加占位值防御检查**

在现有 `require` 校验下方，追加对已知占位值的额外校验：

```kotlin
fun buildOkHttpPinner(): OkHttpCertificatePinner {
    val primaryFingerprint = BuildConfig.CERT_FINGERPRINT_PRIMARY
    val backupFingerprint = BuildConfig.CERT_FINGERPRINT_BACKUP

    require(primaryFingerprint.startsWith("sha256/")) {
        "CERT_FINGERPRINT_PRIMARY 格式错误，需以 sha256/ 开头。"
    }
    require(backupFingerprint.startsWith("sha256/")) {
        "CERT_FINGERPRINT_BACKUP 格式错误，需以 sha256/ 开头。"
    }

    // ✅ 新增：防御占位值（构建阶段应已拦截，此处作为运行时双重保障）
    val knownPlaceholders = setOf(
        "sha256/AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "sha256/BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB="
    )
    require(primaryFingerprint !in knownPlaceholders) {
        "CERT_FINGERPRINT_PRIMARY 仍为占位值，Release 构建必须配置真实证书指纹（ARCH §4.7）"
    }
    require(backupFingerprint !in knownPlaceholders) {
        "CERT_FINGERPRINT_BACKUP 仍为占位值，Release 构建必须配置真实证书指纹（ARCH §4.7）"
    }

    return OkHttpCertificatePinner.Builder()
        .add("api.signinput.com", primaryFingerprint, backupFingerprint)
        .build()
}
```

#### 验收标准

- [ ] Release 构建：未设置环境变量时，Gradle 构建直接 fail（报 `GradleException`）
- [ ] Release 构建：正确设置环境变量时，构建正常通过
- [ ] Debug 构建：不受影响，照常通过
- [ ] `CertificatePinner.buildOkHttpPinner()` 增加占位值防御注释

---

### FIX-03：宽松模式激活路径修复（BUG-005）

**优先级：P0 — 必须优先完成**

#### 问题描述

`CertificatePinner.activateRelaxedMode()` 方法已实现，但调用路径缺失：

当证书固定验证失败时，OkHttp 会抛出 `SSLPeerUnverifiedException`，**但代码中没有任何地方捕获这个异常并调用 `activateRelaxedMode()`**。

导致结果：架构设计的"主备证书均失败 → 自动降级为宽松模式"逻辑完全不工作，证书验证一旦失败就永远失败。

#### 问题位置

```
client-android/app/src/main/java/com/signinput/ime/data/remote/ApiClient.kt
第 44-76 行（okHttpClient 初始化，没有证书失败处理）

client-android/app/src/main/java/com/signinput/ime/core/OptimizeEngine.kt
第 219-241 行（异常捕获块，没有捕获 SSLPeerUnverifiedException）
```

#### 修复方案

**方案：在 `ApiClient` 中增加证书失败检测 + 客户端重建机制**

```kotlin
// ApiClient.kt

// 1. 将 okHttpClient 改为 var，支持运行时重建
@Volatile
private var _okHttpClient: OkHttpClient? = null

private val okHttpClient: OkHttpClient
    get() = _okHttpClient ?: buildOkHttpClient().also { _okHttpClient = it }

// 2. 独立出构建方法
private fun buildOkHttpClient(): OkHttpClient {
    val ctx = appContext
    val useRelaxedMode = ctx != null && CertificatePinner.shouldUseRelaxedMode(ctx)

    if (useRelaxedMode) {
        Timber.w("ApiClient: cert pinning bypassed (relaxed mode active)")
    }

    return OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .addInterceptor(AuthInterceptor)
        .apply {
            if (BuildConfig.CERT_PINNING_STRICT && !useRelaxedMode) {
                certificatePinner(CertificatePinner.buildOkHttpPinner())
            }
        }
        .apply {
            if (BuildConfig.DEBUG) {
                addInterceptor(HttpLoggingInterceptor { msg ->
                    Timber.tag("OkHttp").d(msg)
                }.apply { level = HttpLoggingInterceptor.Level.BODY })
            }
        }
        .build()
}

// 3. 新增：证书固定失败后激活宽松模式并重建客户端
fun handleCertPinningFailure() {
    val ctx = appContext ?: return
    CertificatePinner.activateRelaxedMode(ctx)
    // 重建客户端（下次请求生效）
    synchronized(this) {
        _okHttpClient = null
        _retrofit = null
    }
    Timber.w("ApiClient rebuilt in relaxed mode after cert pinning failure")
}
```

在 `OptimizeEngine.kt` 的异常捕获块中，追加对 `SSLPeerUnverifiedException` 的处理：

```kotlin
// OptimizeEngine.kt 的 optimize() 方法异常捕获

} catch (e: javax.net.ssl.SSLPeerUnverifiedException) {
    // 证书固定验证失败（ARCH §4.7 宽松模式激活路径）
    Timber.w(e, "Cert pinning failure detected, activating relaxed mode")
    ApiClient.handleCertPinningFailure()  // ✅ 激活宽松模式 + 重建客户端
    // 此次请求降级到规则引擎兜底
    val fallbackText = RuleEngine.apply(normalizedText)
    OptimizeResult(
        originalText = normalizedText,
        optimizedText = fallbackText,
        isSuccess = fallbackText != normalizedText,
        source = OptimizeResult.Source.RULE_ENGINE
    )
}
```

#### 验收标准

- [ ] 证书验证失败时，`CertificatePinner.activateRelaxedMode()` 被正确调用
- [ ] 激活宽松模式后，下一次请求使用系统 CA 验证（不再做证书固定）
- [ ] Sentry 上报 `cert_pinning_fallback activated` 事件（现有实现已有，验证触发路径）
- [ ] 单元测试：模拟 `SSLPeerUnverifiedException`，验证宽松模式被激活

---

### FIX-04：离线队列重发机制实现（BUG-006）

**优先级：P1**

#### 问题描述

`OptimizeEngine.handleOffline()` 已将离线文本写入 `offline_queue` 表，但**没有任何地方监听网络恢复并触发重发**。

离线队列中的数据会永久堆积，既浪费存储，也不能为用户补发优化结果。

#### 问题位置

```
client-android/app/src/main/java/com/signinput/ime/core/OptimizeEngine.kt
第 252-282 行（handleOffline，写入队列但无重发逻辑）

client-android/app/src/main/java/com/signinput/ime/data/local/Daos.kt
第 46-66 行（OfflineQueueDao，有 getAll/deleteById/deleteExpired 但未被调用）

client-android/app/src/main/java/com/signinput/ime/SignInputApplication.kt
（缺少网络监听器注册）
```

#### 修复方案

**新增文件：`OfflineQueueWorker.kt`**

```
client-android/app/src/main/java/com/signinput/ime/core/OfflineQueueWorker.kt
```

实现逻辑（伪代码）：

```kotlin
class OfflineQueueWorker(
    private val context: Context,
    private val offlineQueueDao: OfflineQueueDao,
    private val optimizeScope: CoroutineScope
) {

    // 注册网络恢复监听（使用 ConnectivityManager.NetworkCallback）
    fun start() {
        val connectivityManager = context.getSystemService(ConnectivityManager::class.java)
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        connectivityManager.registerNetworkCallback(request, networkCallback)
    }

    fun stop() {
        // 注销监听，释放资源
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            // 网络恢复，触发重发
            optimizeScope.launch {
                replayOfflineQueue()
            }
        }
    }

    // 重发逻辑
    private suspend fun replayOfflineQueue() {
        // 1. 先删除过期条目（expires_at < now）
        offlineQueueDao.deleteExpired()

        // 2. 获取待重发条目
        val pending = offlineQueueDao.getAll()
        if (pending.isEmpty()) return

        Timber.d("OfflineQueueWorker: replaying ${pending.size} queued items")

        // 3. 逐条重发（串行，避免并发打爆 API）
        for (item in pending) {
            try {
                val response = ApiClient.optimizeApi.optimize(
                    OptimizeRequest(text = item.text, mode = item.mode, context = null)
                )
                // 成功：从队列删除
                offlineQueueDao.deleteById(item.id)
                Timber.d("OfflineQueue replayed: \"${item.text}\" → \"${response.optimized}\"")
            } catch (e: UnknownHostException) {
                // 网络再次断开，停止重发，等待下次 onAvailable
                Timber.w("Network lost during offline queue replay, stopping")
                break
            } catch (e: Exception) {
                // 其他错误：保留条目，下次重试
                Timber.w(e, "Failed to replay offline queue item: ${item.id}")
            }
        }
    }
}
```

**修改 `SignInputIME.kt` 或 `SignInputApplication.kt`**：
- 在 IME 创建时初始化 `OfflineQueueWorker` 并调用 `start()`
- 在 IME 销毁时调用 `stop()`

**修改 `OptimizeEngine.kt`**：
- 在 `handleOffline()` 写入队列后，记录日志并通知 `OfflineQueueWorker` 检查是否需要立即重发（如网络已经恢复只是临时抖动）

#### 验收标准

- [ ] 网络断开时，文本正确入队 `offline_queue`（现有功能，验证正常）
- [ ] 网络恢复时，`OfflineQueueWorker.replayOfflineQueue()` 被调用
- [ ] 重发成功后，对应条目从数据库删除
- [ ] 过期条目（`expires_at` 超时）在每次重发前被清理
- [ ] 网络再次中断时，重发循环安全退出（不崩溃）
- [ ] 单元测试：mock OfflineQueueDao，验证重发和删除逻辑

---

## 二、后端任务清单（BFF 后端）

---

### FIX-05：JWT Secret 环境变量校验（C-02）

**优先级：P0 — 必须优先完成**

#### 问题描述

`application.conf` 中 JWT Secret 使用可选环境变量语法 `${?JWT_SECRET}`：

```hocon
jwt {
    secret = ${?JWT_SECRET}   # ← 可选，未设置时为空字符串
```

当 `JWT_SECRET` 环境变量未配置时：
1. `configureSecurity()` 中 `getString()` 返回空字符串
2. `Algorithm.HMAC256("")` 使用空密钥，任何人都可以伪造有效 JWT
3. **这是严重安全漏洞，会导致认证体系完全失效**

`UserRoute.kt` 第53行也有相同问题，直接调用 `getString()` 未做空值校验。

#### 问题位置

```
server-bff/src/main/resources/application.conf
第 13-14 行（jwt.secret 使用可选语法）

server-bff/src/main/kotlin/com/signinput/bff/plugins/Security.kt
第 19-25 行（configureSecurity，未校验 jwtSecret 是否为空）

server-bff/src/main/kotlin/com/signinput/bff/routes/UserRoute.kt
第 53 行（直接使用 jwtSecret 未校验）
```

#### 修复方案

**第一步：`application.conf` — 去掉问号，改为必须的环境变量**

```hocon
jwt {
    # JWT_SECRET 为必需环境变量，未设置时 Ktor 启动报错
    # 要求：至少 32 字节高熵随机字符串，建议使用 openssl rand -base64 64 生成
    secret = ${JWT_SECRET}       # ← 去掉 ? 号，变为必需
    issuer = "sign-input-bff"
    audience = "sign-input-app"
    realm = "Sign-Input BFF"
    expireSeconds = 86400
}
```

**第二步：`Application.kt` — 启动时提前校验所有必需环境变量**

在 `module()` 函数最开头添加启动前校验：

```kotlin
fun Application.module() {
    // ✅ 启动前校验：必需环境变量缺失时立即 fail-fast，不允许以不安全状态运行
    validateRequiredEnvironmentVariables()

    // ... 其余初始化逻辑不变 ...
}

private fun Application.validateRequiredEnvironmentVariables() {
    val required = listOf(
        "JWT_SECRET" to "JWT 签名密钥（建议 openssl rand -base64 64 生成）",
        "DB_URL"     to "PostgreSQL 数据库连接 URL",
        "DB_USER"    to "PostgreSQL 用户名",
        "DB_PASSWORD" to "PostgreSQL 密码",
        "DATA_HMAC_SECRET" to "数据保护 HMAC 密钥",
        "DATA_AES_KEY"     to "数据保护 AES 密钥"
    )

    val missing = required.filter { (key, _) ->
        System.getenv(key).isNullOrBlank()
    }

    if (missing.isNotEmpty()) {
        val details = missing.joinToString("\n") { (key, desc) -> "  - $key：$desc" }
        throw IllegalStateException(
            "BFF 启动失败：以下必需环境变量未配置：\n$details\n" +
            "请在部署环境中配置上述变量后重启服务。"
        )
    }

    // JWT Secret 强度校验（至少 32 字节）
    val jwtSecret = System.getenv("JWT_SECRET") ?: ""
    if (jwtSecret.length < 32) {
        throw IllegalStateException(
            "BFF 启动失败：JWT_SECRET 强度不足（当前 ${jwtSecret.length} 字符，要求 ≥ 32）。\n" +
            "建议使用 openssl rand -base64 64 生成高熵密钥。"
        )
    }

    log.info("Environment variables validated successfully")
}
```

**第三步：`Security.kt` — 增加运行时防御检查**

```kotlin
fun Application.configureSecurity() {
    val jwtSecret   = environment.config.property("jwt.secret").getString()
    val jwtIssuer   = environment.config.property("jwt.issuer").getString()
    val jwtAudience = environment.config.property("jwt.audience").getString()
    val jwtRealm    = environment.config.property("jwt.realm").getString()

    // ✅ 防御性校验（理论上 validateRequiredEnvironmentVariables 已保证，双重保障）
    check(jwtSecret.isNotBlank()) {
        "jwt.secret 为空，JWT 认证无法启动。请检查环境变量 JWT_SECRET 是否正确配置。"
    }
    check(jwtSecret.length >= 32) {
        "jwt.secret 强度不足（${jwtSecret.length} 字符），要求 ≥ 32 字符。"
    }

    // ... 其余代码不变 ...
}
```

#### 验收标准

- [ ] 未设置 `JWT_SECRET` 时，BFF 启动立即 fail，日志输出明确错误信息
- [ ] `JWT_SECRET` 长度 < 32 字符时，BFF 启动 fail
- [ ] 所有必需环境变量正确配置时，BFF 正常启动
- [ ] 单元测试：验证空 jwtSecret 时 `configureSecurity()` 抛出异常
- [ ] `application.conf` 中 `jwt.secret = ${JWT_SECRET}` （无问号）

---

### FIX-06：Token 自动刷新机制（BUG-004）

**优先级：P1（前后端协同任务）**

#### 问题描述

Token 自动刷新分为两部分：

**客户端侧**（frontend-developer）：
- `AuthInterceptor` 没有处理 HTTP 401 响应，Token 过期时请求直接失败
- `VoiceController.checkTokenExpiry()` 中有 `// TODO M3：调用 TokenManager.refreshToken()` 注释，未实现

**服务端侧**（backend-developer）：
- `/api/v1/user/register` 是幂等注册接口，**同一 deviceId 多次注册返回相同 userId + 新 Token**，可以作为 Token 刷新接口使用
- 当前无独立 Token 刷新接口（`/api/v1/user/refresh`）

#### 问题位置（客户端）

```
client-android/app/src/main/java/com/signinput/ime/data/remote/AuthInterceptor.kt
（整个文件，缺少 401 重试逻辑）

client-android/app/src/main/java/com/signinput/ime/core/VoiceController.kt
第 393-399 行（checkTokenExpiry，TODO 未实现）
```

#### 问题位置（服务端）

```
server-bff/src/main/kotlin/com/signinput/bff/routes/UserRoute.kt
（缺少 /refresh 端点，或需要明确 register 的刷新语义）
```

---

#### 后端子任务（backend-developer 负责）

**选项 A（推荐）：新增独立 `/api/v1/user/refresh` 端点**

在 `UserRoute.kt` 的 `route("/user")` 中新增：

```kotlin
// 需要 JWT 认证（authenticate(JWT_AUTH) 包裹）
post("/refresh") {
    // 1. 从当前有效/接近过期的 Token 中提取 userId（通过 getUserId()）
    // 2. 签发新 Token，有效期重置为 86400s
    // 3. 返回 { jwt_token: "..." }
    val userId = call.getUserId()

    val newToken = JwtUtil.sign(
        userId        = userId,
        secret        = jwtSecret,
        issuer        = jwtIssuer,
        audience      = jwtAudience,
        expireSeconds = expireSeconds
    )

    call.respond(HttpStatusCode.OK, TokenRefreshResponse(jwtToken = newToken))
}
```

**注意**：`/refresh` 端点需要当前 Token 仍在有效期内（或在宽限期内）才能调用。如果 Token 完全过期，需要客户端重新走 `/register` 流程。

**选项 B（最小改动）：在 `UserRoute.kt` 的 `/register` 添加注释，明确幂等语义可用于刷新**

如果不新增端点，需要在代码注释中明确：`POST /register` 对已存在 deviceId 返回新 Token，客户端可以凭 deviceId 重新调用以刷新 Token。

**响应模型（需要新增到 `Models.kt`）：**

```kotlin
@Serializable
data class TokenRefreshResponse(
    @SerialName("jwt_token") val jwtToken: String
)
```

**后端验收标准：**
- [ ] `POST /api/v1/user/refresh` 端点实现（需要有效 JWT 认证）
- [ ] 签发新 Token，有效期 86400s
- [ ] Token 完全过期时返回 401（不允许用过期 Token 换新 Token）
- [ ] 单元测试覆盖正常刷新和过期 Token 刷新两种场景

---

#### 客户端子任务（frontend-developer 负责）

**等待后端 FIX-06 服务端部分完成后，再进行客户端修改。**

**第一步：新增 `TokenManager.kt`**

```
client-android/app/src/main/java/com/signinput/ime/data/remote/TokenManager.kt
```

```kotlin
// 伪代码逻辑：
object TokenManager {

    // 刷新 Token（线程安全，防止并发重复刷新）
    // 1. 调用 /api/v1/user/refresh 获取新 Token
    // 2. 成功：调用 AuthInterceptor.setToken(newToken) 并持久化
    // 3. 失败（401/网络错误）：降级，通知用户重新注册
    suspend fun refreshToken(): Boolean
}
```

**第二步：改造 `AuthInterceptor.kt`**

在 `intercept()` 方法中，添加 401 响应处理：

```kotlin
override fun intercept(chain: Interceptor.Chain): Response {
    val request = chain.request().newBuilder()
        .apply {
            if (jwtToken.isNotEmpty()) {
                addHeader("Authorization", "Bearer $jwtToken")
            }
        }.build()

    val response = chain.proceed(request)

    // ✅ 401 自动刷新（仅重试一次，防止无限循环）
    if (response.code == 401 && !request.header("X-Token-Refresh-Retry").equals("true")) {
        response.close()
        val refreshed = runBlocking { TokenManager.refreshToken() }
        if (refreshed) {
            // 用新 Token 重发请求
            val retryRequest = request.newBuilder()
                .header("Authorization", "Bearer $jwtToken")
                .header("X-Token-Refresh-Retry", "true")   // 防止循环
                .build()
            return chain.proceed(retryRequest)
        }
    }

    return response
}
```

**第三步：实现 `VoiceController.checkTokenExpiry()` 中的 TODO**

```kotlin
private suspend fun checkTokenExpiry() {
    val token = AuthInterceptor.getToken()
    if (token.isEmpty()) {
        Timber.w("No JWT token available")
        return
    }

    val expiresIn = JwtDecoder.getExpiresInSeconds(token)
    when {
        expiresIn == null -> Timber.d("JWT token expiry unknown")
        expiresIn <= 0 -> {
            Timber.e("JWT token expired! Attempting refresh before WebSocket connect")
            // ✅ Token 已过期，在建立 WebSocket 前主动刷新
            TokenManager.refreshToken()
        }
        expiresIn < 120 -> {
            Timber.w("JWT token expires in ${expiresIn}s, refreshing proactively")
            // ✅ 即将过期，提前刷新（防止 WebSocket 建立中途收到 4001）
            TokenManager.refreshToken()
        }
        else -> Timber.d("JWT token valid for ${expiresIn}s")
    }
}
```

**客户端验收标准：**
- [ ] `TokenManager.refreshToken()` 实现，调用 `/api/v1/user/refresh`
- [ ] `AuthInterceptor` 捕获 401，自动调用刷新并重试，仅重试一次
- [ ] `VoiceController.checkTokenExpiry()` 中 Token 过期/即将过期时主动刷新
- [ ] 单元测试：模拟 401 响应，验证刷新 + 重试流程
- [ ] 刷新失败时降级处理，不崩溃

---

## 三、验收总标准

### 安全类（P0，合并 Review 前必须通过）

| 检查项 | 负责人 | 标准 |
|--------|--------|------|
| C-01 SQLCipher 内存安全 | frontend-developer | ByteArray 不经 String 中转 |
| C-02 JWT Secret 强度校验 | backend-developer | 空值/弱值启动时 fail-fast |
| NEW-02 证书指纹防御 | frontend-developer | 占位值时 Gradle 构建 fail |

### 功能类（P1，Sprint 内完成）

| 检查项 | 负责人 | 标准 |
|--------|--------|------|
| BUG-005 宽松模式激活路径 | frontend-developer | SSLPeerUnverifiedException 触发 activateRelaxedMode() |
| BUG-006 离线队列重发 | frontend-developer | 网络恢复后自动重发并清理已成功条目 |
| BUG-004 Token 刷新（后端） | backend-developer | /refresh 端点可用 |
| BUG-004 Token 刷新（客户端） | frontend-developer | 401 自动重试 + 到期前主动刷新 |

### 测试覆盖要求

- 每个 FIX 任务至少包含 **1 个单元测试**，覆盖核心修复路径
- P0 安全修复需要 **负向测试**（验证旧的不安全行为不再出现）
- FIX-06 前后端联调后需要 **集成测试**（Token 过期 → 自动刷新 → 请求成功）

---

## 四、执行顺序建议

```
第一波（并行）：
  frontend-developer: FIX-01, FIX-02, FIX-03
  backend-developer:  FIX-05

  ↓ P0 安全问题修复完毕后，进入第二波

第二波（有依赖）：
  backend-developer:  FIX-06（后端 /refresh 端点）
  frontend-developer: FIX-04（BUG-006 离线队列）

  ↓ 后端 FIX-06 完成后

第三波：
  frontend-developer: FIX-06（客户端 TokenManager）
```
