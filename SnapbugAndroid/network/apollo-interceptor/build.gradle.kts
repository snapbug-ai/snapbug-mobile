plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.vanniktech.maven.publish)
}

kotlin {
    // Apollo Kotlin 4+ ships Java 17 bytecode, so this module cannot target 11 like the rest.
    jvmToolchain(17)

    android {
        namespace = "io.snapbug.sdk.apollo"
        compileSdk = 36
        minSdk = 23

        // Host (JVM) unit tests for commonMain — source set: androidHostTest.
        // Without this the commonTest suite only runs under iosSimulatorArm64Test, which
        // is unavailable on Linux CI runners.
        withHostTest { isReturnDefaultValues = true }
    }

    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        val commonMain by getting {
            dependencies {
                api(project(":snapbug"))

                // Compiled against the oldest supported Apollo (4.x). Only the parts of the
                // HTTP interceptor API that are identical in Apollo 4 and 5 are used, so a
                // consumer on Apollo 5 keeps its own newer runtime.
                api(libs.apollo.runtime)
            }
        }

        val commonTest by getting {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.test)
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
        artifactId = "snapbug-apollo-interceptor",
        version = project.property("snapbugVersion.snapbug-apollo-interceptor") as String
    )

    pom {
        name = "Snapbug Apollo Interceptor"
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
