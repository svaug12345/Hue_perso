plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")   // l'interface est écrite en Jetpack Compose
}

android {
    namespace = "com.svaug.huemusique"
    compileSdk = 36   // Android 16

    defaultConfig {
        applicationId = "com.svaug.huemusique"
        minSdk = 26          // Android 8 minimum
        targetSdk = 36
        // ⚠️ À augmenter à CHAQUE mise à jour (versionCode +1, versionName au choix)
        versionCode = 35
        versionName = "3.16.0"
    }

    // Clé de signature fixe : indispensable pour installer une mise à jour
    // par-dessus l'ancienne version sans tout désinstaller (et sans perdre les réglages).
    signingConfigs {
        create("release") {
            storeFile = file("huemusique.jks")
            storePassword = "huemusique"
            keyAlias = "huemusique"
            keyPassword = "huemusique"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
        // Variante « essai » : la MÊME appli, mais avec un autre identifiant (…huemusique.essai) et un autre nom.
        // Android la considère donc comme une appli différente : elle s'installe À CÔTÉ de la version Google Play,
        // directement depuis le fichier APK publié sur GitHub, sans attendre Google. Ses réglages sont séparés.
        create("essai") {
            initWith(getByName("release"))          // mêmes réglages et même signature que la version normale
            applicationIdSuffix = ".essai"
            versionNameSuffix = "-essai"            // la version s'affiche « 3.7.2-essai »
            matchingFallbacks += "release"          // pour les bibliothèques, se comporter comme "release"
        }
    }

    buildFeatures {
        buildConfig = true   // pour afficher la version dans les réglages
        compose = true       // interface en Jetpack Compose (écrans décrits en Kotlin, plus de XML)
    }

    // Les avertissements de "lint" ne doivent pas bloquer la compilation sur GitHub
    // Bouncy Castle contient des fichiers en double pour Java 9+, inutiles sur Android
    packaging {
        resources {
            excludes += setOf(
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
                "META-INF/versions/**/module-info.class",
                "META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA",
            )
        }
    }

    // Le test de démarrage a besoin des textes, images et thèmes de l'appli
    testOptions { unitTests.isIncludeAndroidResources = true }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
        // Quelques briques de Compose sont encore marquées "expérimentales" (feuilles du bas,
        // boutons segmentés, appui long…) : on les autorise une fois pour toutes ici.
        freeCompilerArgs += listOf(
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
            "-opt-in=androidx.compose.foundation.layout.ExperimentalLayoutApi",
        )
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    // Jetpack Compose : la "BOM" fixe des versions compatibles entre elles pour toutes les briques
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.9.3")
    // OkHttp : les requêtes web vers le pont Hue (et le service de découverte de Philips)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Mises à jour depuis l'appli : la bibliothèque officielle de Google Play (« in-app updates »)
    implementation("com.google.android.play:app-update:2.1.0")
    // Bouncy Castle : le chiffrement DTLS du mode fluide (API Entertainment de Hue)
    implementation("org.bouncycastle:bctls-jdk18on:1.80")
    // Test de démarrage (LaunchTest) : un Android simulé, uniquement à la compilation, jamais dans l'appli
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
}
