import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

val kotlin_version: String by project
val ktor_version: String by project
val exposed_version: String by project
val logback_version: String by project

plugins {
    kotlin("jvm") version "1.9.23"
    kotlin("plugin.serialization") version "1.9.23"
    id("io.ktor.plugin") version "2.3.12"
    application
}

group = "com.signinput.bff"
version = "0.1.0"

application {
    mainClass.set("com.signinput.bff.ApplicationKt")

    val isDevelopment: Boolean = project.ext.has("development")
    applicationDefaultJvmArgs = listOf("-Dio.ktor.development=$isDevelopment")
}

repositories {
    mavenCentral()
}

dependencies {
    // ── Ktor Server ──────────────────────────────────────────────
    implementation("io.ktor:ktor-server-core-jvm:$ktor_version")
    implementation("io.ktor:ktor-server-netty-jvm:$ktor_version")
    implementation("io.ktor:ktor-server-content-negotiation-jvm:$ktor_version")
    implementation("io.ktor:ktor-server-websockets-jvm:$ktor_version")
    implementation("io.ktor:ktor-server-auth-jvm:$ktor_version")
    implementation("io.ktor:ktor-server-auth-jwt-jvm:$ktor_version")
    implementation("io.ktor:ktor-server-status-pages-jvm:$ktor_version")
    implementation("io.ktor:ktor-server-call-logging-jvm:$ktor_version")
    implementation("io.ktor:ktor-server-request-validation:$ktor_version")

    // ── Ktor Client（调用 Qwen / 讯飞 等外部 API）─────────────────
    implementation("io.ktor:ktor-client-core-jvm:$ktor_version")
    implementation("io.ktor:ktor-client-okhttp-jvm:$ktor_version")
    implementation("io.ktor:ktor-client-content-negotiation-jvm:$ktor_version")
    implementation("io.ktor:ktor-client-websockets-jvm:$ktor_version")

    // ── Kotlinx Serialization ─────────────────────────────────────
    implementation("io.ktor:ktor-serialization-kotlinx-json-jvm:$ktor_version")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3")

    // ── Exposed ORM + PostgreSQL ──────────────────────────────────
    implementation("org.jetbrains.exposed:exposed-core:$exposed_version")
    implementation("org.jetbrains.exposed:exposed-dao:$exposed_version")
    implementation("org.jetbrains.exposed:exposed-jdbc:$exposed_version")
    implementation("org.jetbrains.exposed:exposed-kotlin-datetime:$exposed_version")
    implementation("org.postgresql:postgresql:42.7.3")
    implementation("com.zaxxer:HikariCP:5.1.0")

    // ── Redis（Jedis）────────────────────────────────────────────
    implementation("redis.clients:jedis:5.1.3")

    // ── JWT（验证 / 签发）────────────────────────────────────────
    implementation("com.auth0:java-jwt:4.4.0")

    // ── Koin 依赖注入 ────────────────────────────────────────────
    implementation("io.insert-koin:koin-ktor:3.5.6")
    implementation("io.insert-koin:koin-logger-slf4j:3.5.6")

    // ── 日志 ────────────────────────────────────────────────────
    implementation("ch.qos.logback:logback-classic:$logback_version")

    // ── 测试 ────────────────────────────────────────────────────
    testImplementation("io.ktor:ktor-server-tests-jvm:$ktor_version")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit:$kotlin_version")
    testImplementation("io.mockk:mockk:1.13.10")
}

tasks.named<JavaExec>("run") {
    val envKeys = listOf(
        "JWT_SECRET", "DB_URL", "DB_USER", "DB_PASSWORD",
        "REDIS_HOST", "REDIS_PASSWORD",
        "QWEN_API_KEY",
        "IFLYTEK_APP_ID", "IFLYTEK_API_KEY", "IFLYTEK_API_SECRET",
        "VOLCENGINE_APP_KEY", "VOLCENGINE_ACCESS_KEY",
        "ASR_DEFAULT_PROVIDER",
        "DATA_HMAC_SECRET", "DATA_AES_KEY", "PORT"
    )
    envKeys.forEach { key ->
        System.getenv(key)?.let { environment(key, it) }
    }
}

tasks.withType<KotlinCompile> {
    kotlinOptions.jvmTarget = "17"
}

tasks.withType<Test> {
    useJUnit()
}
