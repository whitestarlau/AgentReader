import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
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
            implementation(libs.kotlinx.coroutines.core)
        }
        jvmMain.dependencies {
            implementation(compose.desktop.currentOs)
            implementation(libs.kotlinx.coroutines.swing)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
