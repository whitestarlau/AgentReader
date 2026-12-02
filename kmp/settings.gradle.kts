pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        // Compose Multiplatform pre-releases, which kitepdf-compose-viewer's Android artifact asks for.
        maven("https://packages.jetbrains.team/maven/p/cmp/dev")
    }
}

rootProject.name = "agentreader-mobile"

include(":engine")
// Added as their M0/M1 modules land (see docs/kmp-plan.md §3.2):
// include(":ui")
// include(":bridge")
// include(":app-android")
