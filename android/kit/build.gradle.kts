plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

// Everything without a screen. Plain Kotlin, so its tests run on a computer against the real dashboard.
kotlin { jvmToolchain(21) }
java { targetCompatibility = JavaVersion.VERSION_17; sourceCompatibility = JavaVersion.VERSION_17 }
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    compilerOptions.jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
}

dependencies {
    // Observable state that screens read directly; on a computer it is an ordinary library.
    api(platform(libs.compose.bom))
    api(libs.compose.runtime)
    api(libs.coroutines)
    api(libs.serialization)
    api(libs.okhttp)
    testImplementation(libs.junit)
}

tasks.test {
    useJUnit()
    doFirst { reports.junitXml.outputLocation.get().asFile.deleteRecursively() }
    // The live tests need a private dashboard; scripts/kit.sh starts one and names it here.
    // kit_voice.sh names one with pretend speech.
    for (name in listOf("QUACK_TEST_URL", "QUACK_TEST_KEY", "QUACK_VOICE_URL", "QUACK_VOICE_KEY", "QUACK_VOICE_ROBOT")) environment(name, System.getenv(name) ?: "")
    // Test classes run side by side in this many processes; each has the dashboard that belongs to its number.
    maxParallelForks = System.getenv("QUACK_TEST_PARTS")?.toIntOrNull() ?: 1
    outputs.upToDateWhen { false }
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL; events("failed") }
}
