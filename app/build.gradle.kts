plugins {
    alias(libs.plugins.android.application)
    // No org.jetbrains.kotlin.android: AGP 9 has Kotlin support built in.
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.ruskcoder.wavemusic"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.ruskcoder.wavemusic"
        minSdk = 26
        targetSdk = 36
        // CI passes a monotonically increasing code (the run number) so every upload to Play is
        // accepted; local builds keep the values below.
        versionCode = (project.findProperty("versionCode") as String?)?.toIntOrNull() ?: 4
        versionName = (project.findProperty("versionName") as String?) ?: "0.4.0"

        // whisper.cpp (lyrics auto-offset) is built for 64-bit ARM phones only; elsewhere the
        // feature reports itself unavailable and the rest of the app is unaffected.
        ndk {
            abiFilters += "arm64-v8a"
        }
        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_STL=c++_static", "-DCMAKE_BUILD_TYPE=Release")
            }
        }
    }

    ndkVersion = "28.2.13676358"

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    // Release signing comes from the environment (CI secrets); without it the release build falls
    // back to the debug key so local `assembleRelease` keeps working.
    val releaseKeystore = System.getenv("KEYSTORE_FILE")?.takeIf { File(it).isFile }
    if (releaseKeystore != null) {
        signingConfigs.create("release") {
            storeFile = File(releaseKeystore)
            storePassword = System.getenv("KEYSTORE_PASSWORD")
            keyAlias = System.getenv("KEY_ALIAS")
            keyPassword = System.getenv("KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            // NewPipe Extractor uses Rhino via reflection; add keep rules before turning this on.
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Without CI secrets: signed with the local debug key so it installs (Android won't
            // install an unsigned APK) and updates the debug install in place, keeping its data.
            signingConfig = signingConfigs.getByName(if (releaseKeystore != null) "release" else "debug")
        }
        // A copy of the release build that installs beside the real app ("Wave Demo"), with its
        // own empty data: restore demo/wave-demo-backup.zip into it for README screenshots.
        create("demo") {
            initWith(getByName("release"))
            applicationIdSuffix = ".demo"
            versionNameSuffix = "-demo"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // NewPipe Extractor uses java.nio and newer java.time APIs.
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
            )
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.media3.database)
    implementation(libs.media3.session)
    implementation(libs.media3.ui.compose)

    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.newpipe.extractor)
    implementation(libs.haze)
    implementation(libs.reorderable)
    implementation(libs.haze.blur)
    implementation(libs.lucide.icons)
    implementation(libs.androidx.palette)
    implementation(libs.androidx.graphics.shapes)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)

    coreLibraryDesugaring(libs.desugar.jdk.libs.nio)
}
