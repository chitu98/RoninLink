plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.roninlink"
    compileSdk = 35

    // CI build number: every build gets a higher versionCode, which the in-app updater compares.
    val runNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 0

    defaultConfig {
        applicationId = "dev.roninlink"
        minSdk = 26
        targetSdk = 35
        versionCode = 1000 + runNumber
        versionName = "0.25.1" + if (runNumber > 0) " (build $runNumber)" else " (local)"
    }

    // The permanent RoninLink key. CI writes it from the repo secrets SIGNING_KEYSTORE_B64 / SIGNING_PASSWORD.
    // Every build must use it, or phones refuse to update the app.
    val keystore = rootProject.file("signing/roninlink.jks")
    val keyPassword = System.getenv("SIGNING_PASSWORD")
    signingConfigs {
        if (keystore.exists() && keyPassword != null) {
            create("ronin") {
                storeFile = keystore
                storePassword = keyPassword
                keyAlias = "roninlink"
                this.keyPassword = keyPassword
            }
        }
    }

    buildTypes {
        val signing = signingConfigs.findByName("ronin") ?: signingConfigs.getByName("debug")
        debug { signingConfig = signing }
        // 0.24.0: the rider installs the release build (debug Compose runs much slower). R8 optimises the libraries
        // (Compose, coroutines); proguard-rules.pro keeps every RoninLink class as written, so nothing of ours is stripped.
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signing
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { it.testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL; events("failed") } }
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    // applies the startup profiles Compose ships with, also for APKs installed outside the Play Store
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    testImplementation("junit:junit:4.13.2")
    // 0.25.2 screenshot tests (rider 8 Dec: "make sure you see the pages before shipping"): Robolectric draws the real
    // Compose pages on the JVM; CI saves them as PNGs (app/build/screenshots, artifact "screenshots")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation(platform("androidx.compose:compose-bom:2024.10.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
