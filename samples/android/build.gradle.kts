// import com.google.protobuf.gradle.id // TODO: Re-enable when protobuf-gradle-plugin supports AGP 9
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.apollo)

    // TODO: Re-enable when protobuf-gradle-plugin supports AGP 9 (https://github.com/google/protobuf-gradle-plugin/issues/776)
    // alias(libs.plugins.protobuf)
}

android {
    namespace = "io.snapbug.sdk.myapplication"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.snapbug.sdk.myapplication"
        minSdk = 23
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // snapbug-lite reads these from <meta-data> at runtime (no code, release-only).
        // ai.snapbug.KEY must start with "sb_pub_" or LiteConfig treats it as absent.
        manifestPlaceholders["snapbugKey"] = (project.findProperty("snapbugKey") as String?) ?: ""
        manifestPlaceholders["snapbugServer"] =
            (project.findProperty("snapbugServer") as String?) ?: "https://license-dev.snapbug.ai"
    }

    val githubToken = System.getenv("GITHUB_TOKEN_GRPC") ?: ""

    signingConfigs {
        named("debug")  {
            // just a dummy keystore to be able to test the release build
            keyAlias = "release"
            keyPassword = "release"
            storeFile = file("release.jks")
            storePassword = "release"
        }
        register("release")  {
            keyAlias = "release"
            keyPassword = "release"
            storeFile = file("release.jks")
            storePassword = "release"
        }
    }

    buildTypes {
        debug {
            buildConfigField("String", "GITHUB_TOKEN", "\"$githubToken\"")
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = true
            buildConfigField("String", "GITHUB_TOKEN", "\"$githubToken\"")
            signingConfig = signingConfigs.getByName("release")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_11)
    }
}

dependencies {
    // SDK is built from local project sources — never maven-local: settings.gradle.kts
    // substitutes these coordinates with ../../SnapbugAndroid projects. A maven-local path
    // let stale published classes shadow local fixes. -PsnapbugSdkVersion=<version> drops
    // the substitution and resolves that version from Maven Central instead.
    // debug pulls the full SDK; release pulls snapbug-lite.
    debugImplementation(snapbugSdk("snapbug"))
    releaseImplementation(snapbugSdk("snapbug-lite"))


    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)

    implementation(platform(libs.kotlinx.coroutines.bom))
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)

    // region okhttp
    implementation(platform(libs.okhttp.bom))
    implementation(libs.okhttp)
    // endregion

    // region grpc
    implementation(libs.grpc.android)
    implementation(libs.grpc.kotlin.stub)
    implementation(libs.grpc.protobuf.lite)
    implementation(libs.grpc.okhttp)
    implementation(libs.protobuf.kotlin.lite)
    // endregion

    // region coil
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    // endregion

    // region room
    implementation(libs.androidx.room.runtime)
    ksp(libs.androidx.room.compiler)
    // endregion

    // region graphql
    implementation(libs.apollo.runtime)
    //implementation(libs.apollo.http.okhttprealization)
    // endregion

    // region ktor
    implementation(libs.ktor.client.cio)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.core)
    //endregion

    // region datastore
    implementation(libs.androidx.datastore.preferences)
    // endregion
}

apollo {
    service("github") {
        packageName.set("com.github")
    }
}

// TODO: Re-enable when protobuf-gradle-plugin supports AGP 9
// protobuf {
//     protoc {
//         artifact = libs.protobuf.protoc.get().toString()
//     }
//
//     generateProtoTasks {
//         val protocGenJava = libs.grpc.gen.java.get().toString()
//         val protocGenKotlin = libs.grpc.gen.kotlin.get().toString() + ":jdk8@jar"
//
//         plugins {
//             id("java") {
//                 artifact = protocGenJava
//             }
//             id("grpc") {
//                 artifact = protocGenJava
//             }
//             id("grpckt") {
//                 artifact = protocGenKotlin
//             }
//         }
//
//         all().forEach {
//             it.plugins {
//                 id("java") {
//                     option("lite")
//                 }
//                 id("grpc") {
//                     option("lite")
//                 }
//                 id("grpckt") {
//                     option("lite")
//                 }
//             }
//             it.builtins {
//                 id("kotlin") {
//                     option("lite")
//                 }
//             }
//         }
//     }
// }

fun snapbugSdk(artifact: String): String =
    "ai.snapbug:$artifact" + (findProperty("snapbugSdkVersion")?.let { ":$it" } ?: "")
