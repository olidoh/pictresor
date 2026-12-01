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
rootProject.name = "pictresor"
include(":core")
include(":desktop")
// Ohne Android-SDK (z. B. beim Bauen der Windows-App) lässt sich die Android-App mit -Ppictresor.android=false weglassen.
if (providers.gradleProperty("pictresor.android").getOrElse("true") != "false") include(":app")
