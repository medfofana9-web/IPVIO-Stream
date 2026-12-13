import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Optional developer API keys from "secrets.properties" (ignored by Git) or environment variables.
// Normal users enter their own keys in the app (Settings > API keys); without keys the build contains none.
val secrets = Properties().apply {
    val f = rootProject.file("secrets.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun secret(name: String): String =
    (secrets.getProperty(name) ?: System.getenv(name) ?: "").trim().filter { it.isLetterOrDigit() }
// Google sign-in for the optional Google Drive backup (see docs/GOOGLE_DRIVE.md); client IDs contain '-' and '.'
fun secretId(name: String): String =
    (secrets.getProperty(name) ?: System.getenv(name) ?: "").trim().filter { it.isLetterOrDigit() || it == '-' || it == '.' || it == '_' }

// Release signing from "keystore.properties" (ignored by Git, see docs/RELEASE.md). Every release MUST be signed with the
// same key: only then does Android install an update over the old version and keep history, favorites and settings.
val keystore = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val hasKeystore = listOf("storeFile", "storePassword", "keyAlias", "keyPassword").all { !keystore.getProperty(it).isNullOrBlank() }

// Package the exact player assets used by the Mac, phone and website.
val playerAssets = layout.buildDirectory.dir("generated/fofPlayer")
val copyPlayerAssets by tasks.registering(Sync::class) {
    from(rootProject.file("desktop/renderer")) { include("web-sources.js", "guest.css") }
    into(playerAssets)
}
tasks.named("preBuild").configure { dependsOn(copyPlayerAssets) }

android {
    sourceSets.getByName("main").assets.srcDir(playerAssets.get().asFile)
    namespace = "com.ipvio.stream"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.fof.tv"
        minSdk = 24
        targetSdk = 37
        // Raise both for every release; the GitHub release tag must match versionName (e.g. tag "v1.1").
        // CI (GitHub Actions) sets these from the build number so every build installs as an update
        versionCode = System.getenv("FOF_VERSION_CODE")?.toIntOrNull() ?: 4
        versionName = System.getenv("FOF_VERSION_NAME") ?: "1.3"
        // Name under the icon; the debug build overrides it (see buildTypes)
        manifestPlaceholders["appLabel"] = "Fof TV"

        buildConfigField("String", "TMDB_KEY", "\"${secret("TMDB_KEY")}\"")
        buildConfigField("String", "OMDB_KEY", "\"${secret("OMDB_KEY")}\"")
        buildConfigField("String", "GOOGLE_CLIENT_ID", "\"${secretId("GOOGLE_CLIENT_ID")}\"")
        buildConfigField("String", "GOOGLE_CLIENT_SECRET", "\"${secretId("GOOGLE_CLIENT_SECRET")}\"")
    }

    signingConfigs {
        if (hasKeystore) create("release") {
            storeFile = rootProject.file(keystore.getProperty("storeFile"))
            storePassword = keystore.getProperty("storePassword")
            keyAlias = keystore.getProperty("keyAlias")
            keyPassword = keystore.getProperty("keyPassword")
        }
    }

    buildTypes {
        // Test build (Run in Android Studio / debug APK): own app ID, so the private IPVIO app on the TV
        // is not overwritten. Both apps can be installed side by side (own data, own name).
        debug {
            applicationIdSuffix = ".test"
            manifestPlaceholders["appLabel"] = "Fof TV Test"
        }
        release {
            if (hasKeystore) signingConfig = signingConfigs.getByName("release")
            optimization {
                // On (Fof TV): optimizes the libraries only (packageScope), which makes Compose scroll much smoother.
                // Passed the "Launch test" emulator workflow several times. FOF_R8=0 turns it off again.
                enable = System.getenv("FOF_R8") != "0"
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        disable += "UnsafeOptInUsageError"
    }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    // Installs the startup profiles (Compose's own and src/main/baseline-prof.txt) on sideloaded installs too
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")

    implementation("androidx.media3:media3-exoplayer:1.11.1")
    // The player uses the app's HTTP client (secure name lookup)
    implementation("androidx.media3:media3-datasource-okhttp:1.11.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.11.1")
    // MPEG-DASH (.mpd) streams; without it Media3 throws IllegalStateException when such a stream is opened
    implementation("androidx.media3:media3-exoplayer-dash:1.11.1")
    implementation("androidx.media3:media3-ui:1.11.1")
    // Software audio decoder (AC3/E-AC3/DTS ...) for headphones/Bluetooth, see SoftAudio.kt. GPL-3.0 – the reason the app is GPL-3.0.
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.9.0+1")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Secure name lookup (SmartDns): IPTV addresses blocked by home networks
    implementation("com.squareup.okhttp3:okhttp-dnsoverhttps:4.12.0")
    implementation("io.coil-kt:coil-compose:2.7.0")

    implementation("androidx.work:work-runtime-ktx:2.10.0")

    testImplementation("junit:junit:4.13.2")
    // Real JSON implementation for JVM unit tests (the Android android.jar only has stubs that throw).
    // Needed by ListImportLogic.parseTrakt, which swallows the stub exception and returns an empty list.
    testImplementation("org.json:json:20250517")
}
