plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    // Renders composables on the JVM through layoutlib, so a screen can be *looked at* in CI.
    // Every screen in this app has shipped at least one bug that a single glance would have
    // caught, because nothing here has ever been run before it reached the phone.
    alias(libs.plugins.paparazzi)
}

android {
    namespace = "dk.lifelist.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "dk.lifelist.app"
        minSdk = 29
        targetSdk = 35
        // Bumped by CI from the tag, so a downloaded APK can be traced to a release.
        versionCode = (project.findProperty("versionCode") as String?)?.toInt() ?: 1
        versionName = (project.findProperty("versionName") as String?) ?: "0.0.0-dev"
    }

    signingConfigs {
        create("sideload") {
            // A committed keystore, with a password in plain sight, on purpose.
            //
            // Android refuses to update an app signed by a different key, and Gradle's
            // built-in debug key is generated per machine — so every CI run produced a
            // differently-signed APK and every update failed until the app was uninstalled.
            //
            // This key protects nothing. It is not a Play upload key and it identifies no
            // one; its only job is to be *the same key every time*, so v0.6 can replace v0.5
            // on the phone. Publishing anywhere real needs a proper key from CI secrets, and
            // that will be a different signing config, not this one with a better password.
            storeFile = file("keystore/sideload.jks")
            storePassword = "sideload"
            keyAlias = "sideload"
            keyPassword = "sideload"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Every phone this has been put on. The other three kinds of processor were 55 MB.
            ndk { abiFilters += "arm64-v8a" }
            signingConfig = signingConfigs.getByName("sideload")
        }
        debug {
            signingConfig = signingConfigs.getByName("sideload")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin { jvmToolchain(17) }
    // BuildConfig for the version name in a crash report — a stack trace without a
    // version is a stack trace against unknown code.
    buildFeatures { compose = true; buildConfig = true }

    testOptions { unitTests { isIncludeAndroidResources = true } }

    packaging {
        jniLibs { useLegacyPackaging = false }
    }
}

dependencies {
    implementation(libs.maplibre)
    implementation(project(":core"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.camerax.core)
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.view)
    implementation(libs.accompanist.permissions)
    implementation(libs.onnxruntime.android)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    // The whole app, launched on the JVM. Paparazzi draws one screen at a time from made-up
    // arguments, so nothing here had ever run the code that joins them up (§97).
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.androidx.espresso.core)
    debugImplementation(libs.compose.ui.test.manifest)
}

// Robolectric fetches 300 MB of Android by itself, in the middle of a test, with no second try and
// no cache. Maven Central refused GitHub's machines three times in one evening and every test that
// starts the app failed for it. Gradle retries, and keeps what it gets.
// Two configurations, because one would settle on the newer of two versions of a thing.
val robolectricAndroid: Configuration by configurations.creating { isTransitive = false }
val robolectricNewest: Configuration by configurations.creating { isTransitive = false }
dependencies {
    robolectricAndroid(libs.robolectric.android)
    robolectricNewest(libs.robolectric.android.newest)
}
val fetchAndroidForTests by tasks.registering(Copy::class) {
    from(robolectricAndroid, robolectricNewest)
    into(layout.buildDirectory.dir("robolectric"))
}
tasks.withType<Test>().configureEach {
    dependsOn(fetchAndroidForTests)
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.dependency.dir", layout.buildDirectory.dir("robolectric").get().asFile.path)
}
