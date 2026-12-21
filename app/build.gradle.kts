plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.cheesus.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.cheesus.app"
        minSdk = 29
        targetSdk = 36
        versionCode = 15
        versionName = "1.2.1"

        // Phones only (Zapstore takes one arm64 APK per release).
        ndk { abiFilters += "arm64-v8a" }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        viewBinding = true
    }

    // Vosk model files must not be compressed in the APK.
    // If they are compressed, Android's AssetManager cannot read large files
    // via file descriptor, and the model fails to load.
    androidResources {
        noCompress += listOf("mdl", "fst", "int", "ie", "dubm", "mat", "conf")
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.vosk.android)
}
