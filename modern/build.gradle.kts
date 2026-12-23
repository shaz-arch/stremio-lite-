// Stremonino Modern: poster-based screens for newer phones and 4K sticks, on the same shared core as Classic.
// Its own app id, so it installs next to Classic.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.stremonino.modern"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.stremonino.modern"
        minSdk = 26          // Android 8: the bundled fonts' weights need it; every 4K stick and recent phone has it
        targetSdk = 35
        val build = (project.findProperty("buildNumber") as String?)?.toIntOrNull() ?: 1
        versionCode = build
        versionName = "0.1.0 (build $build)"
        // Phones and Fire sticks are ARM: the player's sound decoder only for those.
        ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a") }
    }

    // The same fixed key as Classic (see app/build.gradle.kts), so each new build installs over the last.
    val keyFile = System.getenv("SIGNING_KEY_FILE")?.let { file(it) }
    signingConfigs {
        create("fixed") {
            if (keyFile != null && keyFile.isFile) {
                storeFile = keyFile
                storePassword = System.getenv("SIGNING_PASSWORD")
                keyAlias = "stremonino"
                keyPassword = System.getenv("SIGNING_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (keyFile != null && keyFile.isFile) signingConfig = signingConfigs.getByName("fixed")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    // Android code both apps use as it is (the core has none of its own).
    sourceSets { getByName("main") { java.srcDir("../shared-android") } }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    lint {
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    // One outline icon set (Material Symbols' outlined style) for every icon, all the same weight.
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core:1.13.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    // Posters and backdrops: loading, resizing and caching on disk.
    implementation("io.coil-kt:coil-compose:2.7.0")
    // Trailer previews: IMDb's own trailer files in our own player (cropped, faded, text over them). The start of our own video player.
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    // Stremonino's own player: its picture surface and subtitles.
    implementation("androidx.media3:media3-ui:1.5.1")
    // Sound a device can't play itself (a phone and Dolby Digital Plus, DTS, TrueHD): FFmpeg, built by Jellyfin.
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.5.0+1")
    implementation("com.google.zxing:core:3.3.3")
}
