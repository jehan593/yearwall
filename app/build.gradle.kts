import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// Release signing comes from git-ignored keystore.properties (local) or CI secrets. When it is
// absent, release builds fall back to the committed debug key so local builds still work.
val keystoreProps = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

android {
    namespace = "com.yearwall.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.yearwall.app"
        // FLAG_LOCK (lock-screen wallpaper) needs API 24+; WorkManager + java.time set the
        // practical floor at 26 — everything the Termux original relied on Termux for runs on
        // everything above that.
        minSdk = 26
        targetSdk = 35
        // Overridable via -PappVersionCode=/-PappVersionName= — CI (.github/workflows/build-apk.yml)
        // passes github.run_number so every push gets a strictly increasing versionCode (required
        // for update checkers like Obtainium to see a new build) and its own tag/release rather
        // than overwriting one shared release. Local/default builds fall back to a static version.
        versionCode = (project.findProperty("appVersionCode") as String?)?.toIntOrNull() ?: 1
        versionName = (project.findProperty("appVersionName") as String?) ?: "1.0"

        // Real phones are arm64-v8a (current) or armeabi-v7a (older/budget) — x86/x86_64 only
        // matter for emulators, which aren't a distribution target for a sideloaded APK.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    signingConfigs {
        create("release") {
            if (keystoreProps.isNotEmpty()) {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
        getByName("debug") {
            // Committed keystore (not the AGP-generated one) so every build — local or CI —
            // signs with the same key. Without this, a fresh CI runner would auto-generate a
            // new ~/.android/debug.keystore each run, giving every release a different
            // signature and breaking in-place updates (Obtainium/Android reject cross-signature
            // installs as a version conflict) even though versionCode keeps increasing.
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            // Same committed keystore as the debug signingConfig above — this is the variant CI
            // and local builds actually ship (see build-apk.yml), so it needs the same pinned key
            // for update checkers (Obtainium) and Android itself to accept it as an in-place
            // update rather than a signature conflict.
            signingConfig = if (keystoreProps.isNotEmpty()) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "kotlin/**"
            excludes += "DebugProbesKt.bin"
        }
    }
}

dependencies {
    testImplementation(libs.junit)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    debugImplementation(libs.androidx.ui.tooling)
    implementation(libs.androidx.material3)

    // All the state the Termux original kept in files (last-generated date, design knobs,
    // last error) — no Room: it's a handful of scalar prefs, not relational data.
    implementation(libs.androidx.datastore.preferences)

    // The cron/boot/profile.d trio in one place: single self-rescheduling one-time job at the
    // next local midnight (+ a 24h periodic safety net + a boot/expedited catch-up path).
    implementation(libs.androidx.work.runtime.ktx)
}
