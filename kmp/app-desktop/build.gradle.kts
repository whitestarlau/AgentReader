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
            // jpackage on macOS refuses an app-version whose first number is 0 ("app-version 中的
            // 第一个数字不能为零或负数"), so the bundle is generated as 1.0.0 and the user-visible
            // CFBundleShortVersionString is rewritten to the product version afterwards — see the
            // `createDistributable` hook at the bottom of this file. The About panel reads the same
            // number from the generated APP_VERSION constant.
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
 * Stamps the product version into the packaged bundle.
 *
 * jpackage will not *generate* an app-version starting with 0 on macOS, but macOS itself is happy
 * with `CFBundleShortVersionString = 0.5.0` — so the bundle is generated as 1.0.0 (the build
 * number stays there) and the version users see in Finder / "关于本机" is corrected here.
 */
tasks.matching { it.name == "createDistributable" }.configureEach {
    val version = providers.gradleProperty("agentreader.version").getOrElse("0.0.0")
    doLast {
        if (!System.getProperty("os.name").orEmpty().startsWith("Mac")) return@doLast
        val plist = layout.buildDirectory
            .file("compose/binaries/main/app/AgentReader.app/Contents/Info.plist")
            .get().asFile
        if (!plist.isFile) return@doLast
        // Gradle 9 dropped Project.exec; a plain ProcessBuilder is enough for one PlistBuddy call.
        val process = ProcessBuilder(
            "/usr/libexec/PlistBuddy",
            "-c",
            "Set :CFBundleShortVersionString $version",
            plist.absolutePath,
        ).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText().trim()
        if (process.waitFor() != 0) {
            logger.warn("没能把 CFBundleShortVersionString 改成 $version：$output")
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
    // The zip is named after the product version, not the bundle's jpackage-only 1.x number.
    val projectVersion = providers.gradleProperty("agentreader.version").getOrElse("0.0.0")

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
