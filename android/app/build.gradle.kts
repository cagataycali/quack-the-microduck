import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

fun quack(name: String) = providers.gradleProperty("quack.$name").get()

// The key that signs a release never lies in the repository: scripts/release.sh names a file outside of it.
val signing = providers.environmentVariable("QUACK_SIGNING").orNull?.let { path -> Properties().apply { file(path).inputStream().use(::load) } }

android {
    namespace = "technology.tiny.quack"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = quack("id")
        minSdk = 28
        targetSdk = 37
        versionCode = quack("build").toInt() * 10 + 0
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

// The duck's model is the iPhone app's own file, taken from there so that the repository holds it once.
abstract class DuckModelAsset : DefaultTask() {
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val model: RegularFileProperty
    @get:OutputDirectory abstract val folder: DirectoryProperty
    @TaskAction fun copy() { model.get().asFile.copyTo(folder.file("duck.bin").get().asFile, overwrite = true) }
}
val duckModel = tasks.register<DuckModelAsset>("duckModel") { model = rootProject.layout.projectDirectory.file("../ios/Quack/duck.bin") }
androidComponents { onVariants { it.sources.assets?.addGeneratedSourceDirectory(duckModel, DuckModelAsset::folder) } }

dependencies {
    // Google's watch connection still asks for a Fragment from before permission questions worked with it.
    constraints { implementation(libs.fragment) }
    implementation(project(":look"))
    implementation(libs.compose.material3)
    implementation(libs.compose.preview)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.compose)
    implementation(libs.lifecycle.service)
    implementation(libs.core)
    implementation(libs.work)
    implementation(libs.glance)
    implementation(libs.camera.core)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.compose)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)
    implementation(libs.zxing)
    implementation(libs.play.wearable)
    debugImplementation(libs.compose.tooling)
    debugImplementation(libs.compose.test.manifest)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.test)
    androidTestImplementation(libs.test.junit)
    androidTestImplementation(libs.test.runner)
    androidTestImplementation(libs.test.uiautomator)
}
