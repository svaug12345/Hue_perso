// Où Gradle va chercher les plugins et les bibliothèques
pluginManagement {
    // Le portail Gradle en premier : il fournit tous les plugins Kotlin, ce qui évite de dépendre
    // de Maven Central (qui refuse parfois les serveurs de GitHub : erreur 429) pour les plugins
    repositories { gradlePluginPortal(); google(); mavenCentral() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "HueMusique"
include(":app")
