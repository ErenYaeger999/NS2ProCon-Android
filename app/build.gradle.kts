plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "io.github.ns2pro.android"
    compileSdk = 36
    ndkVersion = "28.2.13676358"
    defaultConfig {
        // Give the UI tests their own target when the real controller is in use.
        applicationId = if (providers.gradleProperty("isolatedLayout").orNull == "true")
            "io.github.ns2pro.android.preview" else "io.github.ns2pro.android"
        minSdk = 30
        targetSdk = 36
        testInstrumentationRunner = "io.github.ns2pro.android.LayoutCheck"
        versionCode = 5
        versionName = "0.3.1"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    externalNativeBuild {
        cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" }
    }
    packaging { jniLibs.useLegacyPackaging = true }
    buildFeatures { compose = true; aidl = true }
}
dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation(project(":protocol"))
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.compose.foundation:foundation:1.9.3")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
}
