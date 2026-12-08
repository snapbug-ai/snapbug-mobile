plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
    id("com.vanniktech.maven.publish") version "0.34.0"
}

// Android: a published AAR. iOS: klibs for Compose Multiplatform apps and the `SnapbugSDK`
// XCFramework of the `Snapbug-lite` pod — the no-op surface (so the shared Swift wrapper
// compiles unchanged) with lite's own SnapbugDebugFeedbackIos, whose report sheet is plain
// UIKit from Kotlin (`:annotation` ReportSheetController, shared with the full SDK). No Compose UI on iOS: it would bloat release apps.
kotlin {
    jvmToolchain(11)

    android {
        namespace = "io.snapbug.sdk.lite"
        compileSdk = 36
        minSdk = 23

        // Host (JVM) unit tests for androidMain — source set: androidHostTest
        withHostTest { isReturnDefaultValues = true }

        // Enable Android resource (R class) generation — Task 7's LiteReportActivity and the
        // API 34+ screenshot prompt dialog read strings via R.string.* (see res/values{,-ru}).
        androidResources.enable = true
    }

    val xcf = org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFrameworkConfig(project, "SnapbugSDK")
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "SnapbugSDK"
            isStatic = true
            // The whole no-op surface, so `import SnapbugSDK` sees exactly what the live and
            // no-op frameworks give the Swift wrapper.
            export(project(":snapbug-no-op"))
            xcf.add(this)
        }
    }

    sourceSets {
        all {
            languageSettings.optIn("io.snapbug.reportcore.InternalSnapbugApi")
        }

        val commonMain by getting {
            dependencies {
                // Every runtime/plugin no-op twin that snapbug-all-no-op wires, minus itself —
                // app code written against the real SDK (debugImplementation(snapbug)) must
                // compile unchanged against releaseImplementation(snapbug-lite).
                api(project(":snapbug-no-op"))

                implementation(project(":report"))
                implementation(libs.kotlinx.coroutines.core)
            }
        }

        val androidMain by getting {
            dependencies {
                // api, not implementation: snapbug-all-no-op exposes :annotation as api too
                // (app code written against io.snapbug.annotation.* via debugImplementation(snapbug)
                // must still resolve after releaseImplementation(snapbug-lite) — see LiteApiSurfaceTest).
                // Android-only: iOS lite draws its sheet in UIKit, without Compose.
                api(project(":annotation"))
                api(libs.grpc.android)
                api(project(":network:okhttp-interceptor-no-op"))
                api(project(":database:room-no-op"))
                api(project(":database:room3-no-op"))
                // No-op WebRTC transport — zero WebRTC code, smaller release APK.
                implementation(project(":transport-webrtc-no-op"))

                implementation(libs.androidx.activity.compose)
                // The real report screen (Task 7): shared AnnotationScreen + a description
                // field and Send button in LiteReportActivity. Compose itself stays
                // `implementation` — only `:annotation` (above) needs to be `api`.
                implementation(compose.runtime)
                implementation(compose.foundation)
                implementation(compose.material3)
                implementation(compose.ui)
            }
        }

        val iosArm64Main by getting
        val iosSimulatorArm64Main by getting
        val iosMain by creating {
            dependsOn(commonMain)
            iosArm64Main.dependsOn(this)
            iosSimulatorArm64Main.dependsOn(this)
            dependencies {
                // The UIKit report sheet shared with the full SDK (ReportSheetController, SNA-268).
                // Only plain UIKit code of :annotation is reached; Kotlin/Native drops the unused
                // Compose code at link time (Compose runtime/ui are already here via :snapbug-no-op).
                implementation(project(":annotation"))
            }
        }

        val androidHostTest by getting {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.test)
            }
        }
    }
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
        artifactId = "snapbug-lite",
        version = project.property("snapbugVersion.snapbug-lite") as String
    )

    pom {
        name = "Snapbug Lite"
        description = "Release-build bug reporting: shake/report → screenshot → annotate → HTTPS upload, no inspector"
        inceptionYear = "2026"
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
