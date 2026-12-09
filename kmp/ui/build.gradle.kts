import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

/**
 * 「关于」页与设置里显示的版本号。
 *
 * 生成的，不是手写的：`gradle.properties` 的 `agentreader.version` 是唯一来源，Android 的
 * versionName、iOS 的 Info.plist、桌面包的短版本号都读同一处，避免三端各写一个数。
 */
val productVersion: String = providers.gradleProperty("agentreader.version").getOrElse("0.0.0")

val generateAppVersion = tasks.register("generateAppVersion") {
    val outputDir = layout.buildDirectory.dir("generated/appVersion")
    inputs.property("version", productVersion)
    outputs.dir(outputDir)
    doLast {
        val packageDir = outputDir.get().dir("com/agentreader/mobile/ui").asFile
        packageDir.mkdirs()
        packageDir.resolve("AppVersion.kt").writeText(
            """
            |package com.agentreader.mobile.ui
            |
            |/** Generated from `agentreader.version` in gradle.properties — do not edit. */
            |const val APP_VERSION: String = "$productVersion"
            |""".trimMargin(),
        )
    }
}

kotlin {
    android {
        namespace = "com.agentreader.mobile.ui"
        compileSdk { version = release(37) { minorApiLevel = 2 } }
        minSdk = 29
        compilerOptions { jvmTarget.set(JvmTarget.JVM_11) }
    }

    // Desktop (Compose for Desktop): the third host, see docs/kmp-plan.md M5.
    jvm()

    iosArm64()
    iosSimulatorArm64()

    targets.withType<KotlinNativeTarget>().configureEach {
        binaries.framework {
            baseName = "AgentReaderKit"
            isStatic = true
        }
    }

    sourceSets {
        commonMain {
            kotlin.srcDir(generateAppVersion.map { layout.buildDirectory.dir("generated/appVersion") })
        }
        commonMain.dependencies {
            // The composables take engine types (LoadedDocument / DocumentEngine) in their API.
            api(project(":engine"))
            api(project(":sync"))
            api(project(":ai"))
            api(project(":tts"))
            api(compose.runtime)
            api(compose.foundation)
            api(compose.material3)
            api(compose.ui)
            // KiteDocLayout / KiteBookmark appear in the composables' public signatures.
            api(libs.kitepdf.compose.viewer)
            // One BackHandler for all three hosts; see AppNavigation.
            implementation(libs.compose.ui.backhandler)
            implementation(libs.kotlinx.coroutines.core)
        }
        androidMain.dependencies {
            // ui-backhandler's Android artifact still asks for activity-compose 1.8.0, whose
            // OnBackPressedDispatcher the back handler registers on. The host already ships 1.13.0,
            // so name the same version here instead of carrying a stale second copy.
            implementation(libs.androidx.activity.compose)
        }
        jvmMain.dependencies {
            implementation(compose.desktop.currentOs)
            implementation(libs.kotlinx.coroutines.swing)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        // The reader tests drive a real DocumentEngine, whose Library takes an okio.Path; okio is
        // an engine implementation detail, so only the tests ask for it directly.
        jvmTest.dependencies {
            implementation(libs.okio)
        }
    }
}
