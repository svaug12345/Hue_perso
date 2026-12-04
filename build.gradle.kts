// Fichier racine : on déclare juste les versions des plugins Android et Kotlin
// (plugin Android 8.9.1 minimum pour compiler avec Android 16 / API 36)
plugins {
    id("com.android.application") version "8.9.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    // Compilateur Jetpack Compose (l'interface de l'appli, depuis la v3) : même version que Kotlin
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
}
