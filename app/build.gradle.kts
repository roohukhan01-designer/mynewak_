plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.roohu.pcbox"
    compileSdk = 34

    defaultConfig {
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
        // Avoid the ZIP compressor allocating a huge heap for bundled runtimes.
        noCompress += listOf("gz", "box64")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
