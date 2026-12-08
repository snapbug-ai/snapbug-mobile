plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "io.snapbug.recorder.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.snapbug.recorder"
        minSdk = 23
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
    }

    signingConfigs {
        create("release") {
            val keystorePath = System.getenv("SNAPBUG_KEYSTORE_PATH") ?: ""
            val keystorePass = System.getenv("SNAPBUG_KEYSTORE_PASSWORD") ?: ""
            val keyAliasValue = System.getenv("SNAPBUG_KEY_ALIAS") ?: ""
            val keyPass = System.getenv("SNAPBUG_KEY_PASSWORD") ?: ""

            if (keystorePath.isNotEmpty()) {
                storeFile = file(keystorePath)
                storePassword = keystorePass
                keyAlias = keyAliasValue
                keyPassword = keyPass
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val releaseConfig = signingConfigs.findByName("release")
            if (releaseConfig?.storeFile != null) {
                signingConfig = releaseConfig
            }
        }
    }
}

dependencies {
    implementation(projects.composeApp)
    implementation(compose.runtime)
    implementation(compose.foundation)
    implementation(compose.material3)
    implementation(compose.ui)
    implementation(libs.androidx.activity.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.core.ktx)
    implementation(libs.snapbug.sdk)
    implementation(libs.snapbug.annotation)
    implementation(libs.snapbug.transport.webrtc)
    // composeApp declares supabase.auth as `implementation` (not `api`), so it isn't exposed
    // transitively — MainActivity references SupabaseClient/handleDeeplinks directly and needs
    // this on its own compile classpath (same pattern as the snapbug.* redeclarations above).
    implementation(libs.supabase.auth)
}
