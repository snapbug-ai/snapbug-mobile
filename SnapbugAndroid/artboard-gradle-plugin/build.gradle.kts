// Gradle-плагин артборда (#228): `plugins { id("ai.snapbug.artboard") }` в settings.gradle.kts клиента.
// Рендер кадров — модуль :artboard-renderer, плагин запускает его на classpath модулей клиента.
plugins {
    id("org.jetbrains.kotlin.jvm")
    `java-gradle-plugin`
    id("com.vanniktech.maven.publish") version "0.34.0"
}

kotlin {
    jvmToolchain(17)
    // Плагин живёт в сборке клиента со встроенным Kotlin его Gradle — stdlib не новее, чем у потребителей SDK.
    coreLibrariesVersion = "2.1.20"
}

dependencies {
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
}

// Версия рендера, который плагин подтягивает в сборку клиента, — та, что вышла вместе с ним.
val rendererVersion = project.property("snapbugVersion.snapbug-artboard-renderer") as String
val rendererAndroidVersion = project.property("snapbugVersion.snapbug-artboard-renderer-android") as String
val groupId = project.property("snapbugGroupId") as String
tasks.processResources {
    inputs.property("rendererVersion", rendererVersion)
    inputs.property("rendererAndroidVersion", rendererAndroidVersion)
    inputs.property("groupId", groupId)
    filesMatching("snapbug-artboard.properties") {
        expand(
            "rendererVersion" to rendererVersion,
            "rendererAndroidVersion" to rendererAndroidVersion,
            "groupId" to groupId,
        )
    }
}

gradlePlugin {
    plugins {
        register("snapbugArtboard") {
            id = "ai.snapbug.artboard"
            implementationClass = "io.snapbug.artboard.gradle.SnapbugArtboardPlugin"
            displayName = "Snapbug Artboard"
            description = "Renders every Compose @Preview into a Snapbug artboard snapshot"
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
        groupId = groupId,
        artifactId = "snapbug-artboard-gradle-plugin",
        version = project.property("snapbugVersion.snapbug-artboard-gradle-plugin") as String
    )

    pom {
        name = "Snapbug Artboard Gradle Plugin"
        description = "Renders every Compose @Preview into a Snapbug artboard snapshot"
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
