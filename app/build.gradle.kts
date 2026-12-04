plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.svaug.huemusique"
    compileSdk = 36   // Android 16

    defaultConfig {
        applicationId = "com.svaug.huemusique"
        minSdk = 26          // Android 8 minimum
        targetSdk = 36
        // ⚠️ À augmenter à CHAQUE mise à jour (versionCode +1, versionName au choix)
        versionCode = 10
        versionName = "2.3.2"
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
    }

    buildFeatures {
        buildConfig = true   // pour afficher la version en haut de l'écran
        viewBinding = true   // accès direct aux vues du layout (b.btnStart, b.visu…)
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

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    // OkHttp : les requêtes web vers le pont Hue (et le service de découverte de Philips)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Bouncy Castle : le chiffrement DTLS du mode fluide (API Entertainment de Hue)
    implementation("org.bouncycastle:bctls-jdk18on:1.80")
}
