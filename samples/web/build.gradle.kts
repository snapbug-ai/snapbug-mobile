@file:OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    wasmJs {
        outputModuleName.set("sample-web")
        browser {
            commonWebpackConfig {
                outputFileName = "sample-web.js"
            }
        }
        binaries.executable()
    }

    sourceSets {
        val wasmJsMain by getting {
            dependencies {
                implementation(snapbugSdk("snapbug-core"))
                implementation(libs.kotlinx.browser)
                // Snapbug.connectionState is a StateFlow — the sample renders it.
                implementation(libs.kotlinx.coroutines.core)
            }
        }
    }
}

// Local sources by default (settings.gradle.kts); -PsnapbugSdkVersion=<version> resolves Maven Central.
fun snapbugSdk(artifact: String): String =
    "ai.snapbug:$artifact" + (findProperty("snapbugSdkVersion")?.let { ":$it" } ?: "")
