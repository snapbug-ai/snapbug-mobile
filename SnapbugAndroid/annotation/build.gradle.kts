plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    id("com.vanniktech.maven.publish") version "0.34.0"
}

kotlin {
    jvmToolchain(11)

    jvm()

    android {
        namespace = "io.snapbug.annotation"
        compileSdk = 36
        minSdk = 23
    }

    listOf(
        iosArm64(),
        iosSimulatorArm64(),
    ).forEach { target ->
        target.binaries.framework {
            baseName = "SnapbugAnnotation"
            isStatic = true
        }
    }

    sourceSets {
        val commonMain by getting {
            dependencies {
                implementation(compose.runtime)
                implementation(compose.foundation)
                implementation(compose.material3)
                implementation(compose.ui)
                implementation(libs.kotlinx.serialization.json)
            }
        }

        val commonTest by getting {
            dependencies {
                implementation(kotlin("test"))
            }
        }

        val androidMain by getting {
            dependencies {
                // BackHandler of the shared report sheet (ReportSheet.kt); both Android hosts
                // (:snapbug, :snapbug-lite) already ship activity-compose.
                implementation(libs.androidx.activity.compose)
            }
        }
        val jvmMain by getting

        val jvmTest by getting {
            dependencies {
                // renderAnnotations draws through Skia; the JVM source set gets skiko's
                // native binary transitively at runtime, tests do not — without this they
                // fail with `Could not initialize class org.jetbrains.skia.Surface`.
                implementation(compose.desktop.currentOs)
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
        artifactId = "snapbug-annotation",
        version = project.property("snapbugVersion.snapbug-annotation") as String
    )

    pom {
        name = "Snapbug Annotation"
        description = "Shared annotation UI and rendering for Snapbug"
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
