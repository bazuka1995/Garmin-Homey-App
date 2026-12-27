import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose)
    alias(libs.plugins.roborazzi)
}

/** The number of commits, so every release installs over the last; 1 without git or its whole history. */
val commits = runCatching {
    fun git(vararg args: String) = providers.exec { commandLine("git", *args); isIgnoreExitValue = true }.standardOutput.asText.get().trim()
    if (git("rev-parse", "--is-shallow-repository") == "false") git("rev-list", "--count", "HEAD").toInt() else 1
}.getOrDefault(1)

android {
    namespace = "dev.garminhomey.companion"
    compileSdk = 37
    compileSdkMinor = 2 // the Compose libraries need Android 37.1 or later to compile against

    defaultConfig {
        applicationId = "dev.garminhomey.companion"
        minSdk = 26
        // Kept at 35: newer targets need an extra permission to reach
        // devices on the home network, such as Homey.
        targetSdk = 35
        versionCode = commits
        versionName = "0.1.$commits"
    }

    signingConfigs {
        // GitHub signs the releases with its HOMEY_KEYSTORE secret. Elsewhere it's that computer's debug key.
        System.getenv("HOMEY_KEYSTORE_FILE")?.let { key ->
            create("release") {
                storeFile = file(key); storePassword = "android"; keyAlias = "homey"; keyPassword = "android"
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    kotlin {
        compilerOptions {
            jvmTarget = JvmTarget.fromTarget("17")
            // Material 3 Expressive parts (floating toolbar, shapes, loading indicator)
            optIn.addAll(
                "androidx.compose.material3.ExperimentalMaterial3Api",
                "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        aidl = true // the Essentials Island SDK (com.sameerasw.island.sdk)
    }

    testOptions {
        unitTests {
            // Screenshot tests (Robolectric) need the app's resources.
            isIncludeAndroidResources = true
        }
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.material3.adaptive)
    implementation(libs.material.kolor)
    implementation(libs.reorderable)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    // Home-screen widget with the starred devices, refreshed in the background.
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)
    implementation(libs.androidx.work.runtime.ktx)

    // Used by the Essentials Island SDK, whose sources are copied in (see its NOTICE.txt).
    implementation(libs.gson)

    // Garmin Connect IQ Mobile SDK: talks to the watch app through Garmin Connect.
    implementation("com.garmin.connectiq:ciq-companion-app-sdk:2.4.0@aar")

    testImplementation(libs.junit)
    testImplementation(libs.json) // real org.json for unit tests (Android's copy is a stub there)

    // Screenshots of the screens, drawn on the PC: ./gradlew :app:recordRoborazziDebug
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.glance.appwidget.testing)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
