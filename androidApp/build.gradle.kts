import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// Upload key for Google Play. Its keystore.properties lives outside the repo; local.properties
// (gitignored) points at it with `pocketmind.keystoreProperties=/abs/path/keystore.properties`.
// Without it, release builds are simply unsigned.
fun loadProps(f: File): Properties =
    Properties().apply { f.inputStream().use { stream -> load(stream) } }

val keystoreProps: Properties? = rootProject.file("local.properties")
    .takeIf { f -> f.exists() }
    ?.let { f -> loadProps(f).getProperty("pocketmind.keystoreProperties") }
    ?.let { path -> file(path) }
    ?.takeIf { f -> f.exists() }
    ?.let { f -> loadProps(f) }

android {
    namespace = "com.akash.pocketmind"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.akash.pocketmind"
        minSdk = 28
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // llama.cpp is built for 64-bit ARM phones only (design §2).
        ndk { abiFilters += "arm64-v8a" }
    }

    if (keystoreProps != null) {
        signingConfigs {
            create("upload") {
                storeFile = file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            if (keystoreProps != null) signingConfig = signingConfigs.getByName("upload")
            // `-Ppocketmind.releaseTest` installs the shrunk release beside the debug app (own id and
            // data) so it can be tried on a phone without wiping the debug app's models. Never for Play.
            if (project.hasProperty("pocketmind.releaseTest")) applicationIdSuffix = ".releasetest"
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
        compose = true
        buildConfig = true
    }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(project(":shared-app"))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.koin.android)
    implementation(libs.work.runtime.ktx)

    testImplementation(libs.junit)
}
