@file:OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    // Screenshot host tests (SdkScreenshotsTest) render every SDK screen state to PNG.
    // Test scope only: nothing from Roborazzi/Robolectric reaches the AAR.
    alias(libs.plugins.roborazzi)
    alias(libs.plugins.vanniktech.maven.publish)
    alias(libs.plugins.buildconfig)
}

// A single snapbug-core artifact holds the core and the plugins. Plugins without a web
// implementation (debug-feedback) live in mobileMain, shared by Android and iOS; the rest is in
// commonMain, including wasmJs.

kotlin {
    jvmToolchain(11)

    android {
        namespace = "io.snapbug.sdk"
        compileSdk = 36
        minSdk = 23

        optimization {
            consumerKeepRules.publish = true
            consumerKeepRules.file("consumer-rules.pro")
        }

        // The module manifest sets networkSecurityConfig="@xml/network_security_config" on the app
        // (cleartext to localhost for direct WS via adb reverse). Without this flag the KMP library
        // plugin does not put res/ into the AAR, and an app without its own copy of that file
        // fails to build with "resource xml/network_security_config not found".
        // The same flag provides the R class for SDK screen resources (fonts, themes, strings).
        androidResources.enable = true

        // Core tests (nonAndroidTest) build SnapbugContext() without arguments, while the Android
        // actual is SnapbugContext(context: Context), so they run only on iOS and wasmJs.
        // Host tests run the plugins' commonTest, mobileTest and androidHostTest.
        // returnDefaultValues: android.util.Log in shared code must not crash host tests;
        // includeAndroidResources: Robolectric screenshots render screens with the real fonts.
        withHostTest {
            isReturnDefaultValues = true
            isIncludeAndroidResources = true
        }
    }

    val xcf = org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFrameworkConfig(project, "SnapbugSDK")

    listOf(
        iosArm64(),
        iosSimulatorArm64(),
    ).forEach { target ->
        target.binaries.framework {
            baseName = "SnapbugSDK"
            isStatic = true
            xcf.add(this)
        }
    }

    wasmJs {
        outputModuleName.set("snapbug")
        browser()
    }

    sourceSets {
        all {
            languageSettings.optIn("io.snapbug.reportcore.InternalSnapbugApi")
        }

        val commonMain by getting {
            dependencies {
                implementation("org.jetbrains.kotlinx:atomicfu:0.23.2")
                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.kotlinx.serialization.json)
                // Network Ktor plugin (io.snapbug.sdk.ktor).
                implementation(libs.ktor.client.core)
                // Compose runtime required by kotlin.compose compiler plugin for all targets
                implementation("org.jetbrains.compose.runtime:runtime:${libs.versions.compose.get()}")
            }
        }

        val commonTest by getting {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.test)
            }
        }

        val mobileMain by creating {
            dependsOn(commonMain)
            dependencies {
                api(project(":annotation"))
                api(project(":report"))
                // ImageBitmap in shared code (ImageDecoder), declared explicitly: metadata
                // compilation does not see the transitive implementation deps of :annotation.
                implementation("org.jetbrains.compose.ui:ui-graphics:${libs.versions.compose.get()}")
                // Modifier/pointerInput/testTag: the timeline wrapper and Modifier.snapbugTap.
                implementation("org.jetbrains.compose.ui:ui:${libs.versions.compose.get()}")
                // Box in SnapbugTimelineRoot: without an explicit dependency the common-metadata
                // compilation (and :assemble/publish) does not see it and fails.
                implementation("org.jetbrains.compose.foundation:foundation:${libs.versions.compose.get()}")
            }
        }

        val mobileTest by creating {
            dependsOn(commonTest)
        }

        val nonAndroidTest by creating {
            dependsOn(commonTest)
        }

        val androidMain by getting {
            dependsOn(mobileMain)
            dependencies {
                implementation(libs.kotlinx.coroutines.android)
                implementation(libs.jakewharton.process.phoenix)
                implementation("com.squareup.okhttp3:okhttp:4.12.0")
                // gzip/brotli of response bodies in the network Ktor plugin.
                implementation(libs.brotli.dec)

                // Compose BOM + overlay UI
                implementation(project.dependencies.platform(libs.androidx.compose.bom))
                implementation(libs.androidx.ui)
                implementation(libs.androidx.ui.graphics)
                implementation(libs.androidx.material3)
                // SDK screens draw Icons.* from material-icons-core. material3 >= 1.4 no longer pulls
                // it in transitively (NoClassDefFoundError: Icons$AutoMirrored$Filled), so declare it
                // explicitly in the consumer's POM.
                implementation(libs.androidx.material.icons.core)
                implementation(libs.androidx.activity.compose)
                implementation(libs.androidx.lifecycle.runtime.ktx)
                implementation(libs.androidx.core.ktx)

                // Media3 for video playback in the preview/marker screen
                implementation(libs.androidx.media3.exoplayer)
                implementation(libs.androidx.media3.ui)

                // CameraX + ML Kit for QR code scanning
                implementation(libs.camerax.camera2)
                implementation(libs.camerax.lifecycle)
                implementation(libs.camerax.view)
                implementation(libs.mlkit.barcode.scanning)
            }
        }

        val androidHostTest by getting {
            dependsOn(mobileTest)
            dependencies {
                implementation(kotlin("test"))
                // Screenshot tests (SdkScreenshotsTest) — host-test classpath only.
                implementation(libs.junit)
                implementation(libs.robolectric)
                implementation(libs.roborazzi)
                implementation(project.dependencies.platform(libs.androidx.compose.bom))
                // Declares androidx.activity.ComponentActivity in the test manifest — the host
                // Activity SdkScreenshotsTest launches with ActivityScenario.
                implementation(libs.androidx.ui.test.manifest)
            }
        }

        val iosArm64Main by getting
        val iosSimulatorArm64Main by getting
        val wasmJsMain by getting {
            dependencies {
                // Browser WebSocket / DOM externals for the wasm transport
                implementation(libs.kotlinx.browser)
            }
        }
        val iosMain by creating {
            dependsOn(mobileMain)
            iosArm64Main.dependsOn(this)
            iosSimulatorArm64Main.dependsOn(this)
            dependencies {
                implementation(libs.ktor.client.core)
                implementation(libs.ktor.client.darwin)

                implementation(libs.ktor.client.content.negotiation)
                implementation(libs.ktor.client.logging)
                implementation(libs.ktor.serialization.kotlinx.json)

                // to store the device id
                implementation("com.russhwolf:multiplatform-settings:1.3.0")
                implementation(libs.androidx.sqlite.bundled)
            }
        }
        val iosTest by creating {
            dependsOn(mobileTest)
            dependsOn(nonAndroidTest)
            getByName("iosArm64Test").dependsOn(this)
            getByName("iosSimulatorArm64Test").dependsOn(this)
        }
        getByName("wasmJsTest").dependsOn(nonAndroidTest)
    }
}

// Robolectric for SDK 35+ needs a Java 21 runtime; the module still compiles to Java 11
// bytecode (jvmToolchain(11)) — only the host-test JVM is newer.
tasks.withType<Test>().configureEach {
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
}


buildConfig {
    packageName("io.snapbug.desktop")

    buildConfigField("APP_VERSION", project.property("snapbugVersion.snapbug-core") as String)
}


mavenPublishing {
    publishToMavenCentral(automaticRelease = true)

    if (project.hasProperty("signing.required") && project.property("signing.required") == "false") {
        // Skip signing
    } else {
        signAllPublications()
    }

    coordinates(
        groupId = project.property("snapbugGroupId") as String,
        artifactId = "snapbug-core",
        version = project.property("snapbugVersion.snapbug-core") as String
    )

    pom {
        name = "Snapbug"
        description = project.property("snapbugDescription") as String
        inceptionYear = "2025"
        url = "https://github.com/snapbug-ai/snapbug-mobile"
        licenses {
            license {
                name = "The Apache License, Version 2.0"
                url = "https://www.apache.org/licenses/LICENSE-2.0.txt"
                distribution = "https://www.apache.org/licenses/LICENSE-2.0.txt"
            }
        }
        developers {
            developer {
                id = "snapbug"
                name = "Open Snapbug"
                url = "https://github.com/snapbug-ai"
            }
        }
        scm {
            url = "https://github.com/snapbug-ai/snapbug-mobile"
            connection = "scm:git:git://github.com/snapbug-ai/snapbug-mobile.git"
            developerConnection = "scm:git:ssh://git@github.com/snapbug-ai/snapbug-mobile.git"
        }
    }
}
