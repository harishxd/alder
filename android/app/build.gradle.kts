import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// The key and its password stay on the developer's laptop (android/keystore/, not on GitHub).
val signing = Properties().apply {
    val f = rootProject.file("keystore/signing.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "com.harish.vault"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.harish.vault"
        minSdk = 30
        targetSdk = 35
        versionCode = 9
        versionName = "4.0"
    }

    // One APK per processor type, each with its own LibreOffice engine (files come from ../engine/prepare.sh).
    // Default: arm64-v8a (normal phones). -Pabi=armeabi-v7a: old 32-bit phones. -Pabi=x86_64: emulator.
    val abi = (findProperty("abi") as String?) ?: "arm64-v8a"
    defaultConfig { ndk { abiFilters += abi } }
    sourceSets.getByName("main") {
        assets.srcDir("../../engine/assets")
        jniLibs.srcDir("../../engine/jni-$abi")
    }
    // Compressed inside the APK (about 95 MB to send instead of 220 MB).
    packaging { jniLibs { useLegacyPackaging = true } }

    signingConfigs {
        create("release") {
            storeFile = file("../keystore/vault.jks")
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += listOf("-opt-in=androidx.compose.animation.ExperimentalSharedTransitionApi")
    }
    buildFeatures { compose = true }
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(bom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    // Google's document scanner; the camera part itself lives in Play services.
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
}
