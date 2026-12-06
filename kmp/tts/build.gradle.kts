plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    jvm {
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11) }
    }

    android {
        namespace = "com.agentreader.mobile.tts"
        compileSdk { version = release(37) { minorApiLevel = 2 } }
        minSdk = 29
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11) }
    }

    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            // ReadAloudController exposes observable state the Compose UI reads directly.
            api(compose.runtime)
            // systemFileSystem() — the cache lives on the same filesystem abstraction as the library.
            implementation(project(":engine"))
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.okio)
            implementation(libs.ktor.client.core)
            // Edge 朗读（微软 read-aloud 端点）是 WebSocket 协议，音频从二进制帧里来。
            implementation(libs.ktor.client.websockets)
        }
        jvmTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
        jvmMain.dependencies {
            implementation(libs.ktor.client.okhttp)
        }
        androidMain.dependencies {
            implementation(libs.ktor.client.okhttp)
        }
        iosMain.dependencies {
            implementation(libs.ktor.client.darwin)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.ktor.client.mock)
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

// Live tests (EdgeTtsLiveTest) are skipped unless EDGE_TTS_LIVE=1; a forked test JVM does not see
// the Gradle client's environment on its own, so forward the one flag that turns them on.
tasks.withType<Test>().configureEach {
    environment("EDGE_TTS_LIVE", System.getenv("EDGE_TTS_LIVE") ?: "")
}
