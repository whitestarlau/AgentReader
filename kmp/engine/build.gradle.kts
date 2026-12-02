import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    alias(libs.plugins.kotlinSerialization)
}

kotlin {
    jvm {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_11) }
    }

    android {
        namespace = "com.agentreader.mobile.engine"
        compileSdk { version = release(36) }
        minSdk = 29
        compilerOptions { jvmTarget.set(JvmTarget.JVM_11) }
    }

    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            // The document types (KiteDocument, KitePage, KiteBookmark) are part of this
            // module's public API, so the engine's consumers need them too.
            api(libs.kitepdf)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.okio)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        jvmMain.dependencies {
            implementation(libs.kitepdf.native.renderer)
        }
        androidMain.dependencies {
            implementation(libs.kitepdf.native.renderer)
        }
        iosMain.dependencies {
            implementation(libs.kitepdf.native.renderer)
        }
    }
}

tasks.withType<Test>().configureEach {
    // AWT rasterization must not need a display.
    systemProperty("java.awt.headless", "true")
}
