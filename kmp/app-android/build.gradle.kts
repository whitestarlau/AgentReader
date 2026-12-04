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
        versionCode = 1
        versionName = "0.1.0"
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
