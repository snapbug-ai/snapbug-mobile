plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.vanniktech.maven.publish)
}

kotlin {
    jvmToolchain(11)

    android {
        namespace = "io.snapbug.sdk.all"
        compileSdk = 36
        minSdk = 23

        // Host (JVM) unit tests for androidMain — source set: androidHostTest
        withHostTest { isReturnDefaultValues = true }
    }

    listOf(
        iosArm64(),
        iosSimulatorArm64(),
    ).forEach { target ->
        target.binaries.framework {
            baseName = "Snapbug"
            isStatic = true
            // Export all KMP modules for iOS consumers
            export(project(":snapbug"))
            export(project(":annotation"))
//            export(project(":files"))
//            export(project(":sharedprefs"))
//            export(project(":datastores"))
//            export(project(":tables"))
        }
    }

    sourceSets {
        val commonMain by getting {
            dependencies {
                api(project(":snapbug"))
                api(project(":annotation"))
//                api(project(":files"))
//                api(project(":sharedprefs"))
//                api(project(":datastores"))
//                api(project(":tables"))
            }
        }

        val androidHostTest by getting {
            dependencies {
                implementation(kotlin("test"))
            }
        }

        val androidMain by getting {
            dependencies {
                api(project(":network:okhttp-interceptor"))
                api(project(":grpc:grpc-interceptor-lite"))
                api(project(":database:room"))
                api(project(":database:room3"))
                // Real WebRTC transport — snapbug-all is the debug variant only.
                // Release consumers use snapbug-all-no-op which wires transport-webrtc-no-op.
                implementation(project(":transport-webrtc"))
                implementation(libs.kotlinx.coroutines.core)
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
        artifactId = "snapbug",
        version = project.property("snapbugVersion.snapbug") as String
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
