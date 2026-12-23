plugins {
    id("com.android.application") version "8.5.2"
    id("org.jetbrains.kotlin.android") version "2.0.20"
}

// The signing key lives in the vault and in the repo's Actions secrets, never in the tree.
// When the workflow writes keystore.jks and passes KEYSTORE_PATH, every build is signed with it,
// so a new APK installs over the previous one. Without it the build falls back to the debug key.
val stableKeystore = file(System.getenv("KEYSTORE_PATH") ?: "keystore.jks")

android {
    namespace = "com.litmaspatra.instinctwidget"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.litmaspatra.instinctwidget"
        minSdk = 26
        targetSdk = 34
        versionCode = 3
        versionName = "0.3.0"
    }

    signingConfigs {
        if (stableKeystore.exists()) {
            create("stable") {
                storeFile = stableKeystore
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        getByName("debug") {
            if (stableKeystore.exists()) signingConfig = signingConfigs.getByName("stable")
        }
        getByName("release") {
            isMinifyEnabled = false
            if (stableKeystore.exists()) signingConfig = signingConfigs.getByName("stable")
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

dependencies {
    implementation("androidx.work:work-runtime-ktx:2.9.1")
}
