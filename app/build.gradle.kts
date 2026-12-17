plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.katha.storyteller"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.katha.storyteller"
        minSdk = 24
        targetSdk = 34
        versionCode = 3
        versionName = "1.3"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

val sherpaAar: File = fileTree("libs").matching { include("*.aar") }.files.firstOrNull()
    ?: throw GradleException("Missing app/libs/sherpa-onnx-<version>.aar - see README (Build).")

dependencies {
    // Offline neural voices engine: any sherpa-onnx-<version>.aar placed in app/libs (GitHub Actions downloads it)
    implementation(files(sherpaAar))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.preference:preference-ktx:1.2.1")
    // unpacks downloaded voice packs (.tar.bz2)
    implementation("org.apache.commons:commons-compress:1.26.2")
}
