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
include(":ui")
include(":sync")
include(":ai")
include(":app-android")
include(":app-desktop")
include(":tts")
include(":secrets")
// Added when they land (see docs/kmp-plan.md §3.2):
// include(":db")
// include(":bridge")
