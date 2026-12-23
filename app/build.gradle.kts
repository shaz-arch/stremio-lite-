plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.stremiolite"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.stremiolite"
        minSdk = 22          // Android 5.1: every Fire TV Stick that runs Stremio
        targetSdk = 35
        // CI passes the GitHub build number, so the app can tell when a newer build is out.
        val build = (project.findProperty("buildNumber") as String?)?.toIntOrNull() ?: 1
        versionCode = build
        versionName = "1.49.0 (build $build)"
    }

    // One fixed key for every build, so each new version installs over the last.
    // The key is never in the repo: CI writes it from the GitHub secrets SIGNING_KEY (base64) and SIGNING_PASSWORD.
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
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Without the key (a local build), the release APK is left unsigned rather than signed with a public key.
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
        buildConfig = true
    }
    lint {
        checkReleaseBuilds = false
        // Only one check, but it fails the build: code that needs a newer Android than 5.1
        // (minSdk) without a version check. Run ./gradlew :app:lintDebug
        checkOnly += "NewApi"
        abortOnError = true
    }
}

// Plain Android views and the Kotlin standard library, plus ZXing's core encoder for QR codes
// (3.3.3 is the last release that runs on Android 5).
dependencies {
    implementation(project(":core"))
    implementation("com.google.zxing:core:3.3.3")
    // The app's own player, with the same sound decoder as Modern.
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.5.0+1")
}
