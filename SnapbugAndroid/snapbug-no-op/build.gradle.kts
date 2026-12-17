plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.vanniktech.maven.publish)
}

// No-op twin of the whole :snapbug: core and all plugins in one artifact, snapbug-core-no-op.

kotlin {
    jvmToolchain(11)

    android {
        namespace = "io.snapbug.sdk"
        compileSdk = 36
        minSdk = 23
    }

    // No XCFramework of its own: the no-op `SnapbugSDK` framework is built by :snapbug-all-no-op,
    // which also hosts the iOS entry point SnapbugDebugFeedbackIos (like Snapbug.start on Android),
    // so snapbug-lite can provide its own entry point with the same API on top of this module.
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        val commonMain by getting {
            dependencies {
                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.kotlinx.serialization.json)
                implementation(libs.ktor.client.core)
                // Compose compiler plugin requires the runtime on the classpath for all targets
                implementation("org.jetbrains.compose.runtime:runtime:${libs.versions.compose.get()}")
                // Modifier appears in the signatures of the timeline twins.
                implementation("org.jetbrains.compose.ui:ui:${libs.versions.compose.get()}")
                // SnapbugReports' twin: its signatures name ReportType/AppInfo (:report) and
                // Annotation (:annotation), exactly like the live :snapbug, which exposes both as api.
                api(project(":report"))
                api(project(":annotation"))
            }
        }

        val androidMain by getting {
            dependencies {
                // SnapbugDebugFeedbackSdk.sheetTheme: the type lives in :annotation,
                // which snapbug-all-no-op / snapbug-lite already expose as api.
                api(project(":annotation"))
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
        artifactId = "snapbug-core-no-op",
        version = project.property("snapbugVersion.snapbug-core-no-op") as String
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
