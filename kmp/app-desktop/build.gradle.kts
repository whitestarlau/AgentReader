import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

dependencies {
    implementation(project(":ui"))
    implementation(project(":engine"))
    implementation(project(":sync"))
    implementation(project(":ai"))
    implementation(project(":tts"))
    implementation(compose.desktop.currentOs)
    implementation(libs.kotlinx.coroutines.swing)
}

compose.desktop {
    application {
        // Same bundle id as the Electron app so both builds write the same userData directory.
        mainClass = "com.agentreader.mobile.desktop.MainKt"
        // Skiko (Compose Desktop's renderer) writes a lock file into `~/.skiko`. On machines where
        // the workspace sandbox blocks writes outside the project, point `user.home` elsewhere.
        System.getenv("AGENTREADER_DEV_HOME")?.let { home -> jvmArgs += "-Duser.home=$home" }
        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "AgentReader"
            packageVersion = "0.4.0"
            description = "AgentReader — AI 辅助的 PDF/EPUB 阅读器"
            vendor = "AgentReader"
            // Signing/notarization stays deferred (docs/kmp-plan.md D5).
            macOS {
                bundleID = "com.agentreader.app"
            }
            windows {
                upgradeUuid = "0f2d1c1e-7a1e-4a67-9a1a-3a1f6f2b9c11"
            }
        }
    }
}
