plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.roohu.pcbox"
    compileSdk = 34

    defaultConfig {
        // Fresh HOT 10S package ID avoids conflicts with earlier test builds
        // that may have been signed with a different temporary CI key.
        applicationId = "com.roohu.pcbox.hot10s"
        minSdk = 26
        targetSdk = 28
        versionCode = 3
        versionName = "0.3"
        ndk { abiFilters += "arm64-v8a" }
    }

    packaging {
        jniLibs { useLegacyPackaging = true }
    }

    androidResources {
        noCompress += listOf("gz")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
