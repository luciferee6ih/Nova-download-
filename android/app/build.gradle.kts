import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
    id("io.github.takahirom.roborazzi")
}

val signing = Properties().apply {
    val f = rootProject.file("signing.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "app.nova.downloader"
    compileSdk = 36
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "app.nova.downloader"
        minSdk = 26
        targetSdk = 36
        versionCode = 7
        versionName = "1.3.1-beta1"
        vectorDrawables { useSupportLibrary = true }
    }

    // play = Play Store rules (no YouTube extraction). foss = GitHub build with the separate
    // NewPipeExtractor backend for YouTube links.
    flavorDimensions += "store"
    productFlavors {
        create("play") {
            dimension = "store"
            buildConfigField("boolean", "YOUTUBE", "false")
        }
        create("foss") {
            dimension = "store"
            buildConfigField("boolean", "YOUTUBE", "true")
            versionNameSuffix = "-foss"
        }
    }

    // Beta 1: per-ABI APKs (64-bit, 32-bit) plus a universal APK for every flavor's release.
    // AAB builds ignore ABI splits (Play generates them), and AGP's pre-bundle step fails when a
    // universal split output exists, so splits are only turned on for APK (assemble) builds.
    val buildingBundle = gradle.startParameter.taskNames.any { it.contains("bundle", ignoreCase = true) }
    splits {
        abi {
            isEnable = !buildingBundle
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = true
        }
    }

    signingConfigs {
        create("release") {
            storeFile = rootProject.file(signing.getProperty("storeFile", "keystore/nova-release.jks"))
            storePassword = signing.getProperty("storePassword", "")
            keyAlias = signing.getProperty("keyAlias", "nova")
            keyPassword = signing.getProperty("keyPassword", "")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Hardening of the shipped binary (the source stays open — see README).
            buildConfigField("boolean", "HARDENED", "true")
            ndk { debugSymbolLevel = "none" }
        }
        debug {
            buildConfigField("boolean", "HARDENED", "false")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += listOf("-opt-in=androidx.compose.material3.ExperimentalMaterial3Api", "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi", "-opt-in=androidx.compose.animation.ExperimentalSharedTransitionApi", "-opt-in=androidx.compose.animation.ExperimentalAnimationApi", "-opt-in=androidx.compose.ui.ExperimentalComposeUiApi")
    }
    buildFeatures { compose = true; buildConfig = true }
    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}", "META-INF/*.version", "DebugProbesKt.bin",
                "META-INF/*.kotlin_module", "kotlin/**", "**/*.proto", "META-INF/com.android.tools/**",
            )
        }
        // Android 15+ requires 16 KB-aligned native libraries; uncompressed .so keeps the alignment.
        // (foss overrides this per variant below: yt-dlp's Python/ffmpeg are executables that must be
        // extracted to nativeLibraryDir.) Only ARM ABIs ship; x86/x86_64 copies of Python/ffmpeg
        // would add ~100 MB to the universal APK for emulators only.
        jniLibs {
            useLegacyPackaging = false
            excludes += setOf("lib/x86/**", "lib/x86_64/**")
        }
        dex { useLegacyPackaging = false }
    }
    androidResources { localeFilters += listOf("en", "fa") }
    bundle {
        language { enableSplit = false }   // in-app language picker needs every locale in the base APK
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.isReturnDefaultValues = true
        unitTests.all { t ->
            t.maxHeapSize = "2g"
            t.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2/")
            t.systemProperty("robolectric.graphicsMode", "NATIVE")
            t.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
        }
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

// Distinct versionCodes per ABI APK (base stays 7 for the universal APK and the AAB):
// armeabi-v7a = 1000 + base, arm64-v8a = 2000 + base, so 64-bit always wins an upgrade.
androidComponents {
    onVariants(selector().withFlavor("store" to "foss")) { variant ->
        // youtubedl-android runs libpython.so / libffmpeg.so as programs from nativeLibraryDir and
        // unzips libpython.zip.so / libffmpeg.zip.so from there: the libs must be extracted at install.
        variant.packaging.jniLibs.useLegacyPackaging.set(true)
    }
    onVariants { variant ->
        variant.outputs.forEach { output ->
            val abi = output.filters.find {
                it.filterType == com.android.build.api.variant.FilterConfiguration.FilterType.ABI
            }?.identifier
            val offset = when (abi) { "armeabi-v7a" -> 1000; "arm64-v8a" -> 2000; else -> 0 }
            if (offset != 0) output.versionCode.set((output.versionCode.orNull ?: 7) + offset)
        }
    }
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

roborazzi { outputDir.set(file("src/test/screenshots")) }

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-process:2.8.7")
    implementation("androidx.lifecycle:lifecycle-service:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("com.squareup.okhttp3:okhttp-dnsoverhttps:4.12.0")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.coil-kt:coil-video:2.7.0")
    // Only the foss flavor bundles the YouTube extractor (NewPipeExtractor); play never sees it.
    "fossImplementation"("com.github.TeamNewPipe.NewPipeExtractor:extractor:v0.24.8")
    // foss only: yt-dlp (Python) + ffmpeg via youtubedl-android (GPL-3.0, AGPL-compatible per AGPLv3 §13).
    "fossImplementation"("io.github.junkfood02.youtubedl-android:library:0.18.1")
    "fossImplementation"("io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("org.robolectric:nativeruntime-dist-compat:1.0.20") // linux-aarch64 native graphics
    testImplementation("androidx.test:core-ktx:1.6.1")
    testImplementation("androidx.test.ext:junit:1.2.1")
    testImplementation("androidx.work:work-testing:2.10.0")
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.43.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.43.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-junit-rule:1.43.1")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
