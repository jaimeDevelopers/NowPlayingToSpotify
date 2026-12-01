pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // Phase 2 only: legacy kaaes Spotify client (removed in Phase 3).
        maven("https://jitpack.io") {
            content { includeGroup("com.github.kaaes") }
        }
    }
}

rootProject.name = "addtracksspotifynowplaying"
include(":app")
