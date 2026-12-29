plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Versionsnummer kommt aus dem GitHub-Build (Laufnummer). Lokal: 1.
// Selbsttest-App: Nummer der zuletzt veröffentlichten Version (-PbuildNumber), damit sie „1.0.384-TEST“ heißt
val buildNumber = (findProperty("buildNumber") as String?)?.toIntOrNull() ?: (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
val keystoreFile = System.getenv("KEYSTORE_FILE")
// Vergleichs-App „Aze-IPTV-46“: gleicher Code, aber alter Abspiel-Baustein (Media3 1.5.1), eigene App neben der normalen.
// Bauen mit:  gradle :app:assembleRelease -Palt=true
val alt = (findProperty("alt") as String?) == "true"
// Selbsttest-App „Aze-Selbsttest“ (Aziz 03.12.): gleicher Code + Knopf „Selbsttest starten“, eigene App-Kennung
// (.selbsttest) neben der normalen App, holt nie Updates. Bauen mit:  gradle :app:assembleRelease -Pselbsttest=true
val selbsttest = (findProperty("selbsttest") as String?) == "true"

android {
    namespace = "de.aze.iptv"
    compileSdk = 36 // Media3 1.11 verlangt 36

    defaultConfig {
        applicationId = "de.aze.iptv"
        minSdk = 23 // Media3 ab 1.9 verlangt Android 6
        targetSdk = 35
        versionCode = buildNumber
        // 2.0 = Endfassung „Final“ (Aziz 29.12.2026: kurzer Name); die letzte Zahl ist die Laufnummer – daran erkennt die App Updates
        versionName = "2.0.$buildNumber"
        vectorDrawables.useSupportLibrary = true
        buildConfigField("String", "UPDATE_REPO", "\"Postmen1971/Aze-iptv-Player-\"")
        // Vergleichs-App: eigener Name und eigene Kennung (läuft neben der normalen), holt nur „alt“-Updates
        buildConfigField("boolean", "ALT", alt.toString())
        manifestPlaceholders["appLabel"] = if (selbsttest) "Aze-Selbsttest" else if (alt) "Aze-IPTV-46" else "@string/app_name"
        if (alt) applicationIdSuffix = ".alt"
        buildConfigField("boolean", "SELFTEST", selbsttest.toString())
        if (selbsttest) {
            applicationIdSuffix = ".selbsttest"
            versionNameSuffix = "-TEST"
        }
        // TMDB-Schlüssel für Ersatz-Cover: kommt aus dem GitHub-Secret TMDB_KEY (leer = aus)
        buildConfigField("String", "TMDB_KEY", "\"${(System.getenv("TMDB_KEY") ?: "").filter { it.isLetterOrDigit() }}\"")
        // Test-Zugänge (Start-Parameter für die Test-Playlist) – nur im Test-Build "qa" an
        buildConfigField("boolean", "TEST_HOOKS", "false")
    }

    signingConfigs {
        if (keystoreFile != null) {
            create("release") {
                storeFile = file(keystoreFile)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS") ?: "aze"
                keyPassword = System.getenv("KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // R8: Code optimieren – Compose läuft im optimierten Build deutlich flüssiger
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (keystoreFile != null) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
        // Test-Build für den automatischen Emulator-Test: wie Release (R8 an), aber mit Test-Zugängen.
        // Wird nie veröffentlicht.
        create("qa") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
            buildConfigField("boolean", "TEST_HOOKS", "true")
            // lesbare Absturzmeldungen im Emulator-Test (Namen nicht verschleiern)
            proguardFiles("proguard-qa.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    // Je Prozessor-Typ eine eigene, kleinere APK (VLC bringt große Bibliotheken mit) plus eine für alle Geräte.
    splits {
        abi {
            isEnable = true
            reset()
            include("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
            isUniversalApk = true
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
    // Kleine Stellen, an denen sich Media3 1.11 und 1.5.1 (Vergleichs-App) im Aufbau unterscheiden – je eine Datei
    sourceSets {
        getByName("main") {
            java.srcDir(if (alt) "src/media3old/java" else "src/media3new/java")
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")

    implementation("androidx.core:core-ktx:1.15.0")
    // Trailer: Skript vor dem Laden der YouTube-Seite (H.264 bevorzugen, siehe YouTubeView)
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    val media3 = if (alt) "1.5.1" else "1.11.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-extractor:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-exoplayer-dash:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    // Ton-Umwandler (FFmpeg) für Dolby AC3/E-AC3, wenn das Gerät den Ton selbst nicht abspielen kann.
    // Fertig gebaute Fassung von Jellyfin (Maven Central); neueste ist für Media3 1.9 gebaut (läuft mit 1.11 –
    // Emulator-Test 16 prüft das), die Vergleichs-App nimmt die zu 1.5 passende.
    implementation(if (alt) "org.jellyfin.media3:media3-ffmpeg-decoder:1.5.0+1" else "org.jellyfin.media3:media3-ffmpeg-decoder:1.9.0+1")

    // Poster und Bilder für Filme & Serien
    implementation("io.coil-kt:coil-compose:2.7.0")
    // für mehr gleichzeitige Cover-Downloads (Coil nutzt OkHttp)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Untertitel ins Deutsche übersetzen (Aziz 12.12.): auf dem Gerät, Sprachpaket je Sprache einmal geladen (~30 MB)
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("com.google.mlkit:language-id:17.0.6")
    // QR-Code für die Handy-Verbindung
    implementation("com.google.zxing:core:3.5.3")

    // VLC als Ausweich-Player (LGPL 2.1, unverändert eingebunden)
    implementation("org.videolan.android:libvlc-all:3.6.0")

    // Automatische Tests der App-Logik
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
