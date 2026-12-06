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
    implementation(project(":secrets"))
    implementation(compose.desktop.currentOs)
    implementation(libs.kotlinx.coroutines.swing)
    testImplementation(kotlin("test"))
}

compose.desktop {
    application {
        // Same bundle id as the Electron app so both builds write the same userData directory.
        mainClass = "com.agentreader.mobile.desktop.MainKt"
        // Packaging (`createDistributable`, `packageDmg`, `zipApp`) needs `jpackage`, which the
        // Android Studio JBR does not ship. Point at a full JDK with
        // `-PjdkHome=/path/to/jdk` or `AGENTREADER_PACKAGING_JDK`; everything else works without it.
        val packagingJdk = (findProperty("jdkHome") as String?) ?: System.getenv("AGENTREADER_PACKAGING_JDK")
        packagingJdk?.let { javaHome = it }
        // Skiko (Compose Desktop's renderer) writes a lock file into `~/.skiko`. On machines where
        // the workspace sandbox blocks writes outside the project, point `user.home` elsewhere.
        System.getenv("AGENTREADER_DEV_HOME")?.let { home -> jvmArgs += "-Duser.home=$home" }
        // The Dock does not read AWT's `apple.awt.application.name`; an un-bundled JVM is labelled
        // after its launcher, which is why `./run.sh` showed "java" under the icon however the
        // process named itself. `-Xdock:name` is the launcher-level switch for that label. It is a
        // macOS-only option, so it is only added when this machine is the one being built on, and
        // jpackage writes the same option into a bundle's .cfg anyway.
        if (System.getProperty("os.name").orEmpty().startsWith("Mac")) {
            jvmArgs += "-Xdock:name=AgentReader"
        }
        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "AgentReader"
            // macOS bundle versions must start at 1 (jpackage refuses "0.x"), so the packaged
            // desktop build carries its own 1.x number while the product line stays 0.4.0 — the
            // About panel says both. Bump this when the first real release ships.
            packageVersion = "1.0.0"
            description = "AgentReader — AI 辅助的 PDF/EPUB 阅读器"
            vendor = "AgentReader"
            // Signing/notarization stays deferred (docs/kmp-plan.md D5).
            //
            // The icons are generated from branding/icon-1024.png by tools/make-icons.py. Without
            // them jpackage quietly ships Compose's default logo, which is not this app.
            macOS {
                bundleID = "com.agentreader.app"
                iconFile.set(rootProject.file("branding/icon.icns"))
            }
            windows {
                upgradeUuid = "0f2d1c1e-7a1e-4a67-9a1a-3a1f6f2b9c11"
                iconFile.set(rootProject.file("branding/icon.ico"))
            }
            linux {
                iconFile.set(rootProject.file("branding/icon-512.png"))
            }
        }
    }
}

/**
 * A distributable zip of the macOS `.app`.
 *
 * `packageDmg` needs `hdiutil`, which macOS refuses outside a normal login session (and which a
 * sandboxed build cannot use at all). `ditto` preserves the bundle's symlinks and signatures, so
 * the zip drags straight into Applications — and it is the artifact CI can produce.
 */
tasks.register<Exec>("zipApp") {
    dependsOn("createDistributable")
    group = "distribution"
    description = "Zips AgentReader.app (macOS) so it can be shipped without hdiutil"

    val appDir = layout.buildDirectory.dir("compose/binaries/main/app/AgentReader.app")
    val zipDir = layout.buildDirectory.dir("compose/binaries/main/zip")
    val arch = System.getProperty("os.arch").let { if (it == "aarch64") "arm64" else it }
    val projectVersion = "1.0.0"

    doFirst {
        val out = zipDir.get().asFile
        out.mkdirs()
        commandLine(
            "ditto",
            "-c", "-k", "--sequesterRsrc", "--keepParent",
            appDir.get().asFile.absolutePath,
            File(out, "AgentReader-$projectVersion-macos-$arch.zip").absolutePath,
        )
    }
}
