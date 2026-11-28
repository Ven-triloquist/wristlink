plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.wristlink"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.wristlink"
        minSdk = 33
        targetSdk = 35
        versionCode = 8
        versionName = "0.7.0-test"
    }

    // CI signs test builds with a fixed key (GitHub secrets) so updates install over each other.
    // Without the env vars (e.g. a local build) the normal debug key is used.
    val keystorePath = System.getenv("WRISTLINK_KEYSTORE")
    if (keystorePath != null) {
        signingConfigs {
            create("test") {
                storeFile = file(keystorePath)
                storeType = "pkcs12"
                storePassword = System.getenv("WRISTLINK_KEYSTORE_PASSWORD")
                keyAlias = "wristlink"
                keyPassword = System.getenv("WRISTLINK_KEYSTORE_PASSWORD")
            }
        }
        buildTypes {
            getByName("debug") { signingConfig = signingConfigs.getByName("test") }
        }
    }

    buildFeatures {
        compose = true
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
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
}
