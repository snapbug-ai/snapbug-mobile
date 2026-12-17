// Android-рендер артборда: те же превью, что у :artboard-renderer, но для модулей без JVM-таргета —
// под Robolectric. Gradle-плагин `ai.snapbug.artboard` добавляет этот AAR в юнит-тестовый classpath
// модуля клиента (только когда запрошен snapbugArtboard) и запускает ArtboardAndroidRender через
// JUnitCore. Код клиента не компилируется вместе с нашим: всё, что нужно, приезжает готовым.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
    id("com.vanniktech.maven.publish") version "0.34.0"
}

android {
    namespace = "io.snapbug.artboard.android"
    compileSdk = 36

    defaultConfig {
        minSdk = 23
    }
}

kotlin {
    // Работает со stdlib клиента: метаданные и вызовы не новее, чем у потребителей SDK.
    coreLibrariesVersion = "2.1.20"
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
    }
}

dependencies {
    api(project(":artboard-renderer"))

    // Версии — нижняя граница: Compose выравнивает свои артефакты по самой новой версии в графе,
    // поэтому в рантайме работает Compose клиента, а не этот.
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation("androidx.compose.foundation:foundation")
    implementation(libs.androidx.ui.test.junit4)
    // Предел ожидания тишины Compose (IdlingPolicies) — у ui-test-junit4 Espresso только в рантайме.
    implementation(libs.androidx.espresso.core)
    implementation(libs.robolectric)
    implementation(libs.junit)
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
        artifactId = "snapbug-artboard-renderer-android",
        version = project.property("snapbugVersion.snapbug-artboard-renderer-android") as String
    )

    pom {
        name = "Snapbug Artboard Renderer for Android"
        description = "Renders Compose @Preview functions of Android-only modules to Snapbug artboard frames under Robolectric"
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
