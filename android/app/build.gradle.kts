plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.eb19.parteb2"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        // Same id and signing key as V1 (versionCode 7, 0.2.6): V2 installs as an update over it.
        applicationId = "com.eb19.parteb"
        minSdk = 26
        targetSdk = 36
        versionCode = 11
        versionName = "2.0.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // V1 was signed with the debug key of the build laptop (~/.android/debug.keystore): updates need that
            // same key. Back that file up; without it, devices must uninstall before installing a new version.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.junit)
}
