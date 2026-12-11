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
        exclusiveContent {
            forRepository { maven("https://raw.githubusercontent.com/HereLiesAz/AzNavRail/update-maven/") }
            filter { includeModule("com.github.HereLiesAz.AzNavRail", "aznavrail-updates-compat") }
        }
        google()
        mavenCentral()
    }
}

rootProject.name = "illumera"
include(":app")
include(":playbackcore")
include(":assrender")
// The module is now located directly in the assrender/ folder
project(":assrender").projectDir = file("assrender")
