plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val spotifyClientId: String =
    (project.findProperty("SPOTIFY_CLIENT_ID") as String?) ?: "YOUR_SPOTIFY_CLIENT_ID"
val spotifyRedirectUri: String =
    (project.findProperty("SPOTIFY_REDIRECT_URI") as String?) ?: "tabletremote://spotify-callback"

val buildNumber: Int = (project.findProperty("BUILD_NUMBER") as String?)?.toIntOrNull() ?: 1
val updateUrl: String = (project.findProperty("UPDATE_URL") as String?) ?: ""

android {
    signingConfigs {
        getByName("debug") {
            storeFile = file("../remote-debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    namespace = "com.example.tabletremote"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.tabletremote"
        minSdk = 26
        targetSdk = 35
        versionCode = buildNumber
        versionName = "1.0"
        manifestPlaceholders["redirectSchemeName"] = spotifyRedirectUri.substringBefore("://")
        manifestPlaceholders["redirectHostName"] = spotifyRedirectUri.substringAfter("://")

        buildConfigField("String", "SPOTIFY_CLIENT_ID", "\"$spotifyClientId\"")
        buildConfigField("String", "SPOTIFY_REDIRECT_URI", "\"$spotifyRedirectUri\"")
        buildConfigField("int", "BUILD_NUMBER", "$buildNumber")
        buildConfigField("String", "UPDATE_URL", "\"$updateUrl\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Sign release with the debug key so the SHA-1 registered at Spotify matches
            // both build types. Replace with your own keystore for real distribution.
            signingConfig = signingConfigs.getByName("debug")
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
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    // Spotify App Remote SDK: drop spotify-app-remote-release-x.y.z.aar into app/libs/
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.aar", "*.jar"))))
    implementation(libs.gson)
    implementation(libs.spotify.auth)

    implementation(libs.play.services.nearby)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
}
