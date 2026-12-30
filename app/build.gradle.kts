plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

android {
    namespace = "io.github.greeeny101.musicplayer"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "io.github.greeeny101.musicplayer"
        minSdk = 29
        // 35, not 36: apps targeting 36 can't lock orientation on Android 16+ tablets.
        targetSdk = 35
        versionCode = 46
        versionName = "0.9.15-beta"

        // Where new versions come from. For trying updates on the virtual tablet: -PtestUpdatePage=http://… (a small
        // server on the Mac) and -PtestVersion=<code>. tools/release.sh refuses to publish a build made with either.
        val testPage = providers.gradleProperty("testUpdatePage").orNull
        buildConfigField("String", "UPDATE_PAGE", "\"${testPage ?: "https://github.com/greeeny101/music-player"}\"")
        manifestPlaceholders["testCleartext"] = (testPage != null).toString()
        providers.gradleProperty("testVersion").orNull?.let {
            versionCode = it.toInt()
            versionName = "0.9.0-test$it"
        }
    }

    // The release key and its password live outside the project, in ~/.gradle/gradle.properties
    // (backed up in Bitwarden; see CLAUDE.md). Without them, release builds come out unsigned.
    val releaseKey = providers.gradleProperty("MUSICPLAYER_KEYSTORE").orNull
    signingConfigs {
        if (releaseKey != null) {
            create("release") {
                storeFile = file(releaseKey)
                storePassword = providers.gradleProperty("MUSICPLAYER_KEYSTORE_PASSWORD").get()
                keyAlias = providers.gradleProperty("MUSICPLAYER_KEY_ALIAS").get()
                keyPassword = storePassword
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

// Room writes each database version's layout here, so later versions can upgrade saved data instead of wiping it.
room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.room.runtime)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.youtube.player.core)
    // The phone link page (phase 5c): a small web server while the app runs, and its QR code.
    implementation(libs.ktor.server.cio)
    implementation(libs.zxing.core)
    // Signing in with Google, to read the bar owner's Private YouTube playlists (step 6e).
    implementation(libs.play.services.auth)

    testImplementation(libs.junit)
}
