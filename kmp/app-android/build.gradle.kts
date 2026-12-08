import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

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

    // 签名材料只放在本地：local.properties 已经在 .gitignore 里，也可以走环境变量，
    // 仓库里不出现任何 keystore 路径或口令。
    val localProperties = Properties().apply {
        rootProject.file("local.properties").takeIf { it.isFile }?.inputStream()?.use { load(it) }
    }
    fun setting(key: String, env: String): String? =
        localProperties.getProperty(key)?.takeIf { it.isNotBlank() }
            ?: System.getenv(env)?.takeIf { it.isNotBlank() }

    val releaseStore = setting("agentreader.releaseStoreFile", "AGENTREADER_RELEASE_STORE_FILE")
    val releaseStorePassword = setting("agentreader.releaseStorePassword", "AGENTREADER_RELEASE_STORE_PASSWORD")
    val releaseKeyAlias = setting("agentreader.releaseKeyAlias", "AGENTREADER_RELEASE_KEY_ALIAS")
    val releaseKeyPassword = setting("agentreader.releaseKeyPassword", "AGENTREADER_RELEASE_KEY_PASSWORD")
    // 四项齐全才算配好；缺一项就当没配，免得半个配置产出一个装不上的包。
    val hasReleaseSigning = listOf(releaseStore, releaseStorePassword, releaseKeyAlias, releaseKeyPassword)
        .all { it != null }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(releaseStore!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        getByName("release") {
            // R8 先不开：KitePDF / kotlinx.serialization 走反射的路径还没写过 keep 规则，
            // 打开就等于赌运行时，等真机跑完整性再说。
            isMinifyEnabled = false
            // 没配 keystore 时退回 debug 签名：这样 assembleRelease 永远产得出能装的包，
            // 而且和手机上那个 debug 包同签名，adb install -r 能直接覆盖、不丢书库。
            // 正式对外之前把 local.properties 的 agentreader.release* 填上即可，不用改代码。
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                logger.lifecycle(
                    "AgentReader: 没配 release keystore（local.properties 的 agentreader.release* " +
                        "或 AGENTREADER_RELEASE_* 环境变量），这次 release 用 debug 签名，只适合自测安装。",
                )
                signingConfigs.getByName("debug")
            }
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
