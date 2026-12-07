import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    // AGP 9 has built-in Kotlin support: the kotlin-android plugin must NOT be applied.
    alias(libs.plugins.androidApplication)
    // The Compose Compiler Gradle plugin is still required when compose = true.
    alias(libs.plugins.composeCompiler)
}

android {
    namespace = "com.agentreader.mobile.android"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.agentreader.mobile"
        minSdk = 29
        targetSdk = 36
        // 与桌面、iOS、以及「关于」页同一个来源：gradle.properties 的 agentreader.version。
        // versionCode 由版本号推导（0.5.0 → 500），保证升级包的数字一定比旧包大。
        val productVersion = providers.gradleProperty("agentreader.version").getOrElse("0.0.0")
        versionName = productVersion
        versionCode = productVersion.split('.').let { parts ->
            (parts.getOrNull(0)?.toIntOrNull() ?: 0) * 10_000 +
                (parts.getOrNull(1)?.toIntOrNull() ?: 0) * 100 +
                (parts.getOrNull(2)?.toIntOrNull() ?: 0)
        }
    }

    buildFeatures {
        compose = true
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_11) }
}

dependencies {
    implementation(project(":ui"))
    // The host constructs the platform voice itself; `:ui` stays platform-agnostic.
    implementation(project(":tts"))
    implementation(project(":secrets"))
    implementation(libs.androidx.activity.compose)
    // MediaSessionCompat: lock-screen and headset controls for read-aloud.
    implementation(libs.androidx.media)
}
