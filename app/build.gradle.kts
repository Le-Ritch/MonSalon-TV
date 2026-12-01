plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ca.monsalon.tv"
    compileSdk = 35

    defaultConfig {
        applicationId = "ca.monsalon.tv"
        minSdk = 29
        targetSdk = 34
        // Chaque compilation GitHub augmente le numéro : la mise à jour s'installe par-dessus.
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "1.${System.getenv("GITHUB_RUN_NUMBER") ?: "0"}"
    }

    signingConfigs {
        create("perso") {
            storeFile = file("perso.keystore")
            storePassword = "monsalon"
            keyAlias = "monsalon"
            keyPassword = "monsalon"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("perso")
        }
        debug {
            signingConfig = signingConfigs.getByName("perso")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}
