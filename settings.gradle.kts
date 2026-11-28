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
    }
}
rootProject.name = "StremioLite"
include(":app")
include(":core")
include(":linux")
// The modern-screen app for newer phones and 4K sticks (Android 8+), on the same shared core.
include(":modern")

