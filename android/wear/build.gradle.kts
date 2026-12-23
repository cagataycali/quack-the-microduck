import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

fun quack(name: String) = providers.gradleProperty("quack.$name").get()

// The key that signs a release never lies in the repository: scripts/release.sh names a file outside of it.
val signing = providers.environmentVariable("QUACK_SIGNING").orNull?.let { path -> Properties().apply { file(path).inputStream().use(::load) } }

android {
    namespace = "technology.tiny.quack.wear"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = quack("id")
        minSdk = 30
        targetSdk = 37
        versionCode = quack("build").toInt() * 10 + 1
        versionName = quack("version")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    signingConfigs {
        if (signing != null) create("release") {
            storeFile = file(signing.getProperty("store"))
            storePassword = signing.getProperty("password")
            keyAlias = signing.getProperty("alias")
            keyPassword = signing.getProperty("password")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    packaging { resources.excludes += setOf("META-INF/{AL2.0,LGPL2.1}", "META-INF/LICENSE*", "DebugProbesKt.bin") }
}

dependencies {
    // Google's watch connection still asks for a Fragment from before permission questions worked with it.
    constraints { implementation(libs.fragment) }
    implementation(project(":look"))
    implementation(libs.wear.compose.material3)
    implementation(libs.wear.compose.foundation)
    implementation(libs.wear.compose.navigation)
    implementation(libs.wear.tiles)
    implementation(libs.wear.protolayout.material3)
    implementation(libs.wear.complications)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.compose)
    implementation(libs.core)
    implementation(libs.play.wearable)
    debugImplementation(libs.compose.tooling)
    androidTestImplementation(libs.test.junit)
    androidTestImplementation(libs.test.runner)
    androidTestImplementation(libs.test.uiautomator)
}
