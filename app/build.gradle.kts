plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.lumen.launcher"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.lumen.launcher"
        minSdk = 22          // Fire OS 5 and newer (every Fire TV still in use)
        targetSdk = 34
        versionCode = 1
        versionName = "1.5.1"
        manifestPlaceholders["homeCategory"] = "android.intent.category.HOME"
        buildConfigField("int", "WEB_PORT", "8765")
        buildConfigField("boolean", "PERF_LOG", "false")
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Signed with the debug key so the APK can be sideloaded without extra setup.
            signingConfig = signingConfigs.getByName("debug")
        }
        // Side-by-side test build ("Lumen Lab"): own package, not a home screen, no Home-button
        // service, its own phone-page port, so it never interferes with the installed launcher.
        create("lab") {
            initWith(getByName("release"))
            applicationIdSuffix = ".lab"
            versionNameSuffix = "-lab"
            manifestPlaceholders["homeCategory"] = "android.intent.category.DEFAULT"
            buildConfigField("int", "WEB_PORT", "8766")
            buildConfigField("boolean", "PERF_LOG", "true")
            matchingFallbacks += "release"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    lint {
        abortOnError = false
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}
