plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "dev.eob2k.passmaker"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.eob2k.passmaker"
        minSdk = 28
        targetSdk = 36
        versionCode = 6
        versionName = "1.5"
    }

    val releaseKey = System.getenv("PASSMAKER_KEYSTORE")
    if (releaseKey != null) {
        signingConfigs.create("release") {
            storeFile = file(releaseKey)
            storePassword = System.getenv("PASSMAKER_KEYSTORE_PASSWORD")
            keyAlias = "passmaker"
            keyPassword = storePassword
        }
    }

    buildTypes {
        // A separate app, PassMaker Dev, so that it can sit beside a release. Its name and icon are in src/debug.
        debug {
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Without the release key, the debug key keeps the build installable.
            signingConfig = signingConfigs.getByName(if (releaseKey != null) "release" else "debug")
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.zxing.core)
    implementation(libs.camera.camera2)
    implementation(libs.camera.view)

    testImplementation(libs.junit)
}
