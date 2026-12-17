plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kotlin.serialization)
    id("com.vanniktech.maven.publish") version "0.34.0"
}

// The .snapbug report package (commonMain, including jvm, which the desktop reads) and the report
// code shared by the SDK and snapbug-lite (mobileMain: shake, report assembly) in one artifact.
kotlin {
    jvmToolchain(11)

    jvm()

    android {
        namespace = "io.snapbug.report"
        compileSdk = 36
        minSdk = 23

        // Host (JVM) unit tests: commonTest + mobileTest — source set androidHostTest
        withHostTest { isReturnDefaultValues = true }
    }

    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        all {
            languageSettings.optIn("io.snapbug.reportcore.InternalSnapbugApi")
        }

        val commonMain by getting {
            dependencies {
                api(libs.kotlinx.io.core)
                implementation(libs.kotlincrypto.hash.sha2)
                implementation(libs.kotlinx.serialization.json)
            }
        }

        val commonTest by getting {
            dependencies {
                implementation(kotlin("test"))
            }
        }

        val mobileMain by creating {
            dependsOn(commonMain)
            dependencies {
                implementation(libs.kotlinx.coroutines.core)
            }
        }
        val mobileTest by creating {
            dependsOn(commonTest)
            dependencies {
                implementation(libs.kotlinx.coroutines.test)
            }
        }
        val androidMain by getting { dependsOn(mobileMain) }
        val androidHostTest by getting { dependsOn(mobileTest) }

        val iosArm64Main by getting
        val iosSimulatorArm64Main by getting
        val iosMain by creating {
            dependsOn(mobileMain)
            iosArm64Main.dependsOn(this)
            iosSimulatorArm64Main.dependsOn(this)
        }
        val iosTest by creating {
            dependsOn(mobileTest)
            getByName("iosArm64Test").dependsOn(this)
            getByName("iosSimulatorArm64Test").dependsOn(this)
        }
    }
}

tasks.withType<Test>().configureEach {
    systemProperty("snapbug.goldenDir", layout.projectDirectory.dir("golden").asFile.absolutePath)
    providers.systemProperty("snapbug.updateGolden").orNull?.let { systemProperty("snapbug.updateGolden", it) }
    inputs.dir(layout.projectDirectory.dir("golden")).optional()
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
        artifactId = "snapbug-report",
        version = project.property("snapbugVersion.snapbug-report") as String
    )

    pom {
        name = "Snapbug Report"
        description = "The .snapbug report package (writer and strict reader) and the report code shared by the SDK and snapbug-lite"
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
