plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kotlin.serialization)
    id("com.vanniktech.maven.publish") version "0.34.0"
}

kotlin {
    jvmToolchain(11)

    android {
        namespace = "io.snapbug.sdk.transport.webrtc"
        compileSdk = 36
        minSdk = 23

        optimization {
            consumerKeepRules.publish = true
            consumerKeepRules.file("consumer-rules.pro")
        }

        // Host (JVM) unit tests: source set androidHostTest (RelaySignalingUrlTest) plus
        // commonTest (the iOS test binary cannot link without WebRTC.framework, so this is
        // the only locally runnable target). returnDefaultValues: android.util.Log in
        // commonMain code paths must not crash host tests.
        withHostTest { isReturnDefaultValues = true }
    }

    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        val commonMain by getting {
            dependencies {
                implementation(project(":snapbug"))
                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.kotlinx.serialization.json)

                // WebRTC KMP — multiplatform WebRTC (Android, iOS, JS)
                implementation("com.shepeliev:webrtc-kmp:0.125.11")

                // Ktor WebSocket client for signaling
                implementation(libs.ktor.client.core)
                implementation("io.ktor:ktor-client-websockets:${libs.versions.ktor.get()}")
            }
        }

        val commonTest by getting {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.test)
            }
        }

        val androidMain by getting {
            dependencies {
                implementation(libs.ktor.client.okhttp)
            }
        }

        val androidHostTest by getting {
            dependencies {
                implementation(kotlin("test"))
            }
        }

        val iosArm64Main by getting
        val iosSimulatorArm64Main by getting
        val iosMain by creating {
            dependsOn(commonMain)
            iosArm64Main.dependsOn(this)
            iosSimulatorArm64Main.dependsOn(this)
            dependencies {
                implementation(libs.ktor.client.darwin)
            }
        }
    }
}

// WebRTC.framework reaches consumers through the app-level CocoaPods/SPM integration, so the
// standalone iOS unit-test binary cannot link ("ld: framework 'WebRTC' not found") and used to
// fail any repo-wide `./gradlew iosSimulatorArm64Test`. commonTest for this module is covered by
// testAndroidHostTest instead; keep the unlinkable iOS test tasks disabled rather than red.
listOf(
    "linkDebugTestIosArm64",
    "linkDebugTestIosSimulatorArm64",
    "iosArm64Test",
    "iosSimulatorArm64Test",
).forEach { taskName ->
    tasks.matching { it.name == taskName }.configureEach { enabled = false }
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
        artifactId = "snapbug-transport-webrtc",
        version = project.property("snapbugVersion.snapbug-transport-webrtc") as String
    )

    pom {
        name = "Snapbug Transport WebRTC"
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
