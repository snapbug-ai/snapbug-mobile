plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.vanniktech.maven.publish)
}

kotlin {
    jvmToolchain(11)

    android {
        namespace = "io.snapbug.sdk.all.noop"
        compileSdk = 36
        minSdk = 23
    }

    // Produces an XCFramework with the SAME module name as the live one (:snapbug), so
    // `import SnapbugSDK` compiles unchanged and a Release configuration can link this one
    // instead. Without it iOS had no release story at all: CocoaPods/SPM only ever got the live
    // framework, so an App Store build shipped 31 MB of Compose/Skia AND ran the overlay in
    // front of real users. Android has had `snapbug-no-op` for exactly this since the start.
    // Built here, not in :snapbug-no-op, because the iOS entry SnapbugDebugFeedbackIos lives
    // here — snapbug-lite replaces it with its own over the same core no-op.
    val xcf = org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFrameworkConfig(project, "SnapbugSDK")
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "SnapbugSDK"
            isStatic = true
            export(project(":snapbug-no-op"))
            xcf.add(this)
        }
    }

    sourceSets {
        val commonMain by getting {
            dependencies {
                api(project(":snapbug-no-op"))
                api(project(":annotation"))
//                api(project(":files-no-op"))
//                api(project(":sharedprefs-no-op"))
//                api(project(":datastores-no-op"))
//                api(project(":tables-no-op"))
            }
        }

        val androidMain by getting {
            dependencies {
                api(libs.grpc.android)
                api(project(":network:okhttp-interceptor-no-op"))
                api(project(":database:room-no-op"))
                api(project(":database:room3-no-op"))
                // No-op WebRTC transport — zero WebRTC code, smaller release APK.
                implementation(project(":transport-webrtc-no-op"))
            }
        }

        val iosArm64Main by getting
        val iosSimulatorArm64Main by getting
        val iosMain by creating {
            dependsOn(commonMain)
            iosArm64Main.dependsOn(this)
            iosSimulatorArm64Main.dependsOn(this)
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
        artifactId = "snapbug-no-op",
        version = project.property("snapbugVersion.snapbug-no-op") as String
    )

    pom {
        name = "Snapbug No Op"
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
