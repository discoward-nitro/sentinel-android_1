plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.sentinel.mark2"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.sentinel.mark2"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.0"

        // >>> The address of your live SENTINEL server. Change it here if it ever moves. <<<
        buildConfigField("String", "APP_URL", "\"https://mark-2-26uv.onrender.com/\"")
    }

    // A fixed signing key, so every new build installs over the old one
    // (no need to uninstall first). It is a public "debug" key, fine for a personal app.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildFeatures {
        buildConfig = true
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
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-ktx:1.9.0")
}
