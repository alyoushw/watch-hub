plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.alyoushw.watchhub"
    compileSdk = 35
    val privatePreview = System.getenv("WATCHHUB_PREVIEW") == "true"
    // The full car version (side build of feat/android-auto-full): its own id, so it installs beside the car preview.
    val autoFull = privatePreview && System.getenv("WATCHHUB_AUTO_FULL") == "true"

    defaultConfig {
        applicationId = if (autoFull) "com.alyoushw.watchhub.autofull" else if (privatePreview) "com.alyoushw.watchhub.smartpreview" else "com.alyoushw.watchhub"
        manifestPlaceholders["appLabel"] = if (autoFull) "Watch Hub Auto كامل" else if (privatePreview) "Watch Hub الجديد" else "@string/app_name"
        minSdk = 26
        targetSdk = 35
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // The CI run number is the build number ("build-84"): the app compares it with the newest
        // release to offer updates. Local builds count as 0 (always older).
        val build = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 0
        versionCode = 100 + build
        // The shown version is a clean counter from the VERSION file (1, 2, 3…), bumped per release.
        // versionCode stays tied to the CI run number so updates always install over older ones.
        val rel = rootProject.file("VERSION").takeIf { it.exists() }?.readText()?.trim()?.toIntOrNull() ?: 1
        versionName = "$rel" + if (privatePreview) "-preview" else ""
        buildConfigField("int", "BUILD_NUMBER", "$build")
        buildConfigField("boolean", "IS_PREVIEW", privatePreview.toString())
        buildConfigField("boolean", "AUTO_FULL", autoFull.toString())
        val tmdbKey = System.getenv("WATCHHUB_TMDB_KEY").orEmpty().trim()
        if (System.getenv("GITHUB_ACTIONS") == "true" && tmdbKey.isBlank()) {
            throw GradleException("Configure the WATCHHUB_TMDB_KEY repository secret before building a distributable APK")
        }
        buildConfigField("String", "TMDB_KEY", "\"${tmdbKey.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r")}\"")
        val animeifyToken = System.getenv("WATCHHUB_ANIMEIFY_TOKEN").orEmpty().trim()
        buildConfigField("String", "ANIMEIFY_TOKEN", "\"${animeifyToken.replace("\\", "\\\\").replace("\"", "\\\"")}\"")
        // Optional: Xtream accounts baked into the build and added to "قنواتي" on first launch, so a
        // shared/trial copy already has them (JSON array of {name, host, user, pass}). Kept in a repo
        // secret, never in source. Only private/preview builds carry them, never the public release.
        val defaultAccounts = if (privatePreview) System.getenv("WATCHHUB_DEFAULT_ACCOUNTS").orEmpty().trim() else ""
        buildConfigField("String", "DEFAULT_ACCOUNTS", "\"${defaultAccounts.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r")}\"")
    }

    // A fixed release key (from CI secrets) lets new APKs install over old ones and keep the data.
    // Without the secrets, builds fall back to the debug key.
    val releaseKeystore = System.getenv("WATCHHUB_KEYSTORE")?.let { file(it) }?.takeIf { it.exists() }
    signingConfigs {
        // Shared debug key (standard public "android" passwords) checked into the repo, so every
        // CI build is signed the same way and installs over the previous one without uninstalling.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (releaseKeystore != null) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = System.getenv("WATCHHUB_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("WATCHHUB_KEY_ALIAS")
                keyPassword = System.getenv("WATCHHUB_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // R8 shrinks code and resources: the app was installing at ~100 MB mostly because unused library code stayed in.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        textReport = true
        textOutput = file("build/reports/lint-results.txt")
    }

    packaging {
        resources {
            // Duplicate metadata files shipped by the Anthropic SDK's dependencies (Jackson, OpenTelemetry).
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/INDEX.LIST",
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
                "META-INF/*.kotlin_module",
            )
        }
    }
}

dependencies {
    implementation("org.libtorrent4j:libtorrent4j:2.1.0-39")
    // Slim build: the torrent engine's native libraries (about 59 MB) are left out, so torrent sources say "engine unavailable".
    // To bring torrents back, see archive/removed-features/README.md.
    implementation("org.jsoup:jsoup:1.18.3")
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core-ktx:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    implementation(libs.androidx.core.ktx)
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("com.google.android.gms:play-services-cast-framework:21.5.0")
    implementation("androidx.mediarouter:mediarouter:1.7.0")
    // Was pulled in by the ML Kit libraries (now removed); the cast chooser dialog needs it on the compile classpath.
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("org.nanohttpd:nanohttpd:2.3.1")
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.okhttp)
    // Encrypted address lookup for film sites some providers hide (17 KB).
    implementation(libs.okhttp.doh)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil.compose)
    // Slim build: the Claude smart-search library (about 40% of the app's code) is left out; see archive/removed-features.
    implementation(libs.androidx.work)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.okhttp)
    // FFmpeg audio decoders (Dolby AC3 / E-AC3, DTS, MP2…) for devices without them, like car screens.
    implementation(libs.media3.ffmpeg)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.ui)
    implementation(libs.androidx.car.app)
    // Watch Hub account: Google sign-in and sync (Firebase, configured at runtime from the web app).
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play)
    implementation(libs.googleid)
    implementation(libs.zxing.core)
    debugImplementation(libs.androidx.compose.ui.tooling)
}

// ---------------------------------------------------------------------------
// Old-Android safety net (permanent): a regex that uses a Unicode *script* or
// *block* property (e.g. \p{IsLatin}, \p{Hiragana}) compiles fine on modern
// Android but throws at runtime on Android 9 and older TV boxes (Sony, some
// Xiaomi), crashing the app at startup before anything can catch it. We hit
// this twice. This check fails the build — every build, debug and release,
// local and CI — if such a property appears in the source, naming the file and
// line, so it can never reach a device again. General categories like \p{L},
// \p{N}, \p{Nd}, \p{Mn} are fine and stay allowed; use plain character ranges
// (A-Za-z, \u3040-\u30FF, …) instead of script names.
val checkUnsupportedRegex by tasks.registering {
    group = "verification"
    description = "Fails if a regex uses a Unicode script/block property that crashes on old Android."
    val srcDir = file("src/main")
    doLast {
        // One- and two-letter Unicode general categories + POSIX classes that old Android DOES support.
        val okNames = setOf(
            "L", "Lu", "Ll", "Lt", "Lm", "Lo", "M", "Mn", "Mc", "Me", "N", "Nd", "Nl", "No",
            "P", "Pc", "Pd", "Ps", "Pe", "Pi", "Pf", "Po", "S", "Sm", "Sc", "Sk", "So",
            "Z", "Zs", "Zl", "Zp", "C", "Cc", "Cf", "Cs", "Co", "Cn",
            "Alpha", "Digit", "Alnum", "Space", "Punct", "Upper", "Lower", "Blank",
            "Cntrl", "Graph", "Print", "XDigit", "ASCII", "javaLetter", "javaLetterOrDigit",
        )
        // Matches \p{...} or \P{...} with one or two leading backslashes (normal or raw string).
        val prop = Regex("""\\{1,2}[pP]\{([^}]*)}""")
        val offenders = mutableListOf<String>()
        srcDir.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { f ->
            f.readLines().forEachIndexed { idx, line ->
                prop.findAll(line).forEach { m ->
                    val name = m.groupValues[1].trim().removePrefix("^")
                    val bad = name.startsWith("Is") || name.startsWith("In") ||
                        name.startsWith("sc=") || name.startsWith("script=") ||
                        name.startsWith("blk=") || name.startsWith("block=") ||
                        (name.length > 2 && name !in okNames)
                    if (bad) offenders += "  ${f.relativeTo(projectDir)}:${idx + 1}  ->  \\p{$name}"
                }
            }
        }
        if (offenders.isNotEmpty()) {
            throw GradleException(
                "Regex uses a Unicode script/block property that CRASHES on Android 9 / old TV boxes.\n" +
                    "Replace it with a plain character range (see XtreamApi.kt / NextUi.kt). Found:\n" +
                    offenders.joinToString("\n"),
            )
        }
    }
}
tasks.named("preBuild") { dependsOn(checkUnsupportedRegex) }
