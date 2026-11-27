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
rootProject.name = "elm327-emulator"
// core: the adapter and the cars (common Kotlin); shared: the Compose Multiplatform app and the transports;
// androidApp: the Android entry point. The iOS app (iosApp) embeds shared as the framework «Shared».
include(":core")
include(":shared")
include(":androidApp")
