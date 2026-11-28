plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "dev.wristlink"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.wristlink"
        minSdk = 33
        targetSdk = 35
        versionCode = 2
        versionName = "0.2.0-test"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}
