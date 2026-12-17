// Рендер кадров артборда (#228): находит @Preview в скомпилированных классах модуля клиента и рисует
// каждое в PNG через ImageComposeScene. Запускается Gradle-плагином `ai.snapbug.artboard` отдельным
// JVM-процессом на classpath модуля клиента — поэтому Compose здесь compileOnly: в рантайме работает
// Compose самого клиента, а не наш.
plugins {
    id("org.jetbrains.kotlin.jvm")
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
    id("com.vanniktech.maven.publish") version "0.34.0"
}

kotlin {
    jvmToolchain(17)
    // Рендер работает со stdlib клиента: метаданные и вызовы не новее, чем у потребителей SDK.
    coreLibrariesVersion = "2.1.20"
}

val cmp = libs.versions.compose.get()

dependencies {
    compileOnly("org.jetbrains.compose.runtime:runtime:$cmp")
    compileOnly("org.jetbrains.compose.ui:ui:$cmp")
    compileOnly("org.jetbrains.compose.foundation:foundation:$cmp")
    compileOnly(libs.kotlinx.coroutines.core)
    // ASM читает аннотации превью из class-файлов, не загружая классы.
    implementation("org.ow2.asm:asm:9.8")

    testImplementation(kotlin("test"))
    testImplementation("org.jetbrains.compose.runtime:runtime:$cmp")
    testImplementation("org.jetbrains.compose.foundation:foundation:$cmp")
    testImplementation(compose.desktop.currentOs)
    testImplementation("org.jetbrains.compose.ui:ui-tooling-preview:$cmp")
}

tasks.test {
    useJUnitPlatform()
    systemProperty("java.awt.headless", "true")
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
        artifactId = "snapbug-artboard-renderer",
        version = project.property("snapbugVersion.snapbug-artboard-renderer") as String
    )

    pom {
        name = "Snapbug Artboard Renderer"
        description = "Renders Compose @Preview functions to PNG frames for the Snapbug artboard"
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
