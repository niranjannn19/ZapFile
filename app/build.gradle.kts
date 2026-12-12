import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

/*
 * The upload key lives OUTSIDE the project (never in the code folder), next to its password file:
 *   ../../ZapFile-keys/upload-keystore.jks and ../../ZapFile-keys/keystore.properties
 * keystore.properties holds storeFile, storePassword, keyAlias and keyPassword.
 * Without that file, the release build is signed with the debug key so it can still be tried on a phone.
 */
val keystoreProperties = Properties().apply {
    val file = rootProject.file("../ZapFile-keys/keystore.properties")
    if (file.isFile) file.inputStream().use { load(it) }
}

android {
    namespace = "app.zapfile"
    compileSdk = 36

    defaultConfig {
        // Change this to your own unique id before publishing, e.g. "com.yourname.zapfile".
        applicationId = "app.zapfile"
        minSdk = 26          // Android 8.0
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // AI Enlarge brings native code (LiteRT). Only phone chips are included, to keep the app small.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
    // The AI model is read straight from the app package, so it must not be squeezed.
    androidResources {
        noCompress += "tflite"
        // Only ship the languages the app itself is translated into (see res/xml/locales_config.xml),
        // so library screens never show up in a language the rest of the app doesn't speak.
        localeFilters += listOf("en", "en-rXA")
    }

    signingConfigs {
        if (keystoreProperties.containsKey("storeFile")) {
            create("upload") {
                storeFile = rootProject.file("../ZapFile-keys/" + keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // R8 removes unused code and resources, and makes the rest smaller and faster.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("upload") ?: signingConfigs.getByName("debug")
        }
        // The release code (shrunk by R8) under its own app id, signed with the debug key, so it can be
        // tried on a phone next to the normal app without touching that app's files or history.
        create("releaseCheck") {
            initWith(getByName("release"))
            applicationIdSuffix = ".check"
            versionNameSuffix = "-check"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
        debug {
            // Lets testers switch to "English (XA)", which makes every text longer and accented,
            // to check that screens still fit when the app is translated.
            isPseudoLocalesEnabled = true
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

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.appcompat) // per-app language on Android 8 to 12
    implementation(libs.haze) // frosted "glass" blur (Apache 2.0), used only through ui/design/Glass.kt
    implementation(libs.androidx.lifecycle.runtime.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.datastore.preferences)

    // Phase 1c: background work, photo rotation info, and PDF editing (Apache 2.0 licence).
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.exifinterface)
    implementation(libs.pdfbox.android)

    // Phase 1d: MP3 encoding in pure Java (a port of LAME, LGPL 2.1+). No native code.
    implementation(libs.jump3r)

    // Phase 2: writing HEIC photos on phones that have the hardware for it (Apache 2.0).
    implementation(libs.androidx.heifwriter)

    // Phase 2: video conversion with the phone's own video chips (Media3 Transformer, Apache 2.0).
    implementation(libs.media3.transformer)
    implementation(libs.media3.effect)
    implementation(libs.media3.common)

    // Phase 2: ZIP, TAR, GZ and 7Z archives (Apache Commons Compress, Apache 2.0; XZ for 7Z, public domain/0BSD).
    implementation(libs.commons.compress)
    implementation(libs.tukaani.xz)

    // AI Enlarge: Google's LiteRT runs the Real-ESRGAN model on the phone's graphics chip or processor (Apache 2.0).
    implementation(libs.litert)

    // Drag to move pages in Organize Pages (Apache 2.0).
    implementation(libs.reorderable)

    // Phase 4: drawing SVG pictures (AndroidSVG by Paul LeBeau, Apache 2.0).
    implementation(libs.androidsvg)

    testImplementation(libs.junit)
}
