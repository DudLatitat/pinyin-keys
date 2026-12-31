plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.pinyinkeys.ime"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.pinyinkeys.ime"
        minSdk = 26
        // Runs the on-device tests in app/src/androidTest (see .github/workflows/device-test.yml).
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        targetSdk = 35
        // versionCode must go up for every install-over-update: CI uses its run number.
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 2
        versionName = "1.13.2"
    }

    // Release signing. The keystore and passwords come from GitHub Actions secrets via
    // environment variables; nothing secret is ever in this file. If they're missing
    // (e.g. a local build), the release build is simply left unsigned.
    val ksPath = System.getenv("SIGNING_KEYSTORE_PATH")
    signingConfigs {
        if (ksPath != null) {
            create("release") {
                storeFile = file(ksPath)
                storePassword = System.getenv("SIGNING_STORE_PASSWORD")
                keyAlias = System.getenv("SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // Modern phones are 64-bit ARM; excluding 32-bit/x86 JNI slices keeps the release APK lean.
            ndk { abiFilters += listOf("arm64-v8a") }
            if (ksPath != null) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    // Keep the word-sequence model uncompressed in the APK so it can be memory-mapped
    // (read in place) instead of loaded into memory. See NgramModel.kt.
    androidResources { noCompress += "bin" }
    // Unit tests run on the computer (not a phone); Android calls like Log just do nothing.
    testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    // Standard Material line icons for the keyboard's buttons (AndroidX, no tracking;
    // unused icons are removed from release builds by R8).
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.savedstate:savedstate-ktx:1.2.1")
    implementation("androidx.core:core-ktx:1.15.0")
    // Installs the ahead-of-time compile list that Compose ships, so the keyboard runs
    // compiled code from the start (Play Store does this automatically; sideloads don't).
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    // JSON parsing for the translation API (official Kotlin library, no tracking).
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    // HTTP/2 connection pooling & keep-alive for low-latency cloud translation (Apache 2.0).
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Local Chinese -> tone-marked Pinyin with phrase-level polyphone disambiguation (Apache 2.0).
    implementation("com.github.houbb:pinyin:0.4.0")
    // Optional on-device EN <-> ZH translation (~35 MB model downloaded on demand, 20–50ms offline).
    implementation("com.google.mlkit:translate:17.0.3")
    // Background work (network calls) without freezing the keyboard.
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // EncryptedSharedPreferences: stores the API key encrypted with the Android Keystore.
    implementation("androidx.security:security-crypto:1.0.0")
    // Room: the on-device database for saved sentences (AndroidX, no network, no tracking).
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    // Unit tests only (not in the app): JUnit 4.
    testImplementation("junit:junit:4.13.2")
    // On-device tests only (not in the app): run on an emulator in CI, tapping the real keys.
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
}

// Optional local APK export: when APK_OUTPUT_DIR is set (via environment variable, never
// hardcoded in this public repo) and the target folder is reachable, copy built APKs there.
val apkOutDir = System.getenv("APK_OUTPUT_DIR")?.takeIf { it.isNotBlank() }
if (apkOutDir != null) {
    tasks.register<Copy>("exportApks") {
        val dest = file(apkOutDir)
        onlyIf { dest.exists() || dest.mkdirs() }
        from(layout.buildDirectory.dir("outputs/apk")) {
            include("**/*.apk")
            exclude("**/*androidTest*.apk")
        }
        into(dest)
        eachFile { relativePath = RelativePath(true, name) }
        includeEmptyDirs = false
    }
}
