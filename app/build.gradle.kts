plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "org.codeaurora.snapcam"
    compileSdk = 34

    defaultConfig {
        // Whitelist package name agar semua ID lensa (UW=2, Main=1, Macro=3) terbaca di Xiaomi/Poco
        applicationId = "org.codeaurora.snapcam"
        minSdk = 26
        targetSdk = 34
        versionCode = 2
        versionName = "2.0-FluxCamPro"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
}
