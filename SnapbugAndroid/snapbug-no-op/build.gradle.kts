plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.vanniktech.maven.publish)
}

// No-op двойник :snapbug целиком: ядро и все плагины одним артефактом snapbug-core-no-op (SNA-141).

kotlin {
    jvmToolchain(11)

    android {
        namespace = "io.snapbug.sdk"
        compileSdk = 36
        minSdk = 23
    }

    // Без своего XCFramework: no-op фреймворк `SnapbugSDK` собирает :snapbug-all-no-op, где
    // живёт и iOS-вход SnapbugDebugFeedbackIos (как на Android — Snapbug.start), чтобы
    // snapbug-lite мог дать свой вход с тем же API поверх этого модуля.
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
                // Modifier в сигнатурах двойников таймлайна.
                implementation("org.jetbrains.compose.ui:ui:${libs.versions.compose.get()}")
            }
        }

        val androidMain by getting {
            dependencies {
                // SnapbugDebugFeedbackSdk.sheetTheme (SNA-272) — the type lives in :annotation,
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
