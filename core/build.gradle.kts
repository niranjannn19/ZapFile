import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The "brains" of the app: formats, the conversion matrix and search.
// Plain Kotlin with no Android code, so its tests run on your computer in seconds.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    // Turns the conversion options into text, so they can be handed to the background worker.
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
}
