plugins {
    id("com.android.application")
}

android {
    namespace = "app.ringline"
    compileSdk = 37

    defaultConfig {
        // Working id. The real one is chosen before the first release.
        applicationId = "app.ringline"
        minSdk = 35
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Debug key until a release key is chosen.
            signingConfig = signingConfigs.getByName("debug")
        }
        // Same as release, plus a test-data hook that refuses to run on a real phone.
        create("bench") {
            initWith(getByName("release"))
            matchingFallbacks += listOf("release")
            applicationIdSuffix = ".bench"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}
