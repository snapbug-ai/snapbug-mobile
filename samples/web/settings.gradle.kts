// Standalone build: open this folder in the IDE directly.
// The SDK is built from local sources in ../../SnapbugAndroid (composite build),
// and versions come from SnapbugAndroid's catalog, so the sample always tracks the SDK.
rootProject.name = "sample-web"

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    // No repositoriesMode: the Kotlin/Wasm plugin registers its own Node.js/Yarn/Binaryen
    // distribution repositories per project, which a stricter mode would reject.
    repositories {
        google()
        mavenCentral()
    }
    versionCatalogs {
        create("libs") {
            from(files("../../SnapbugAndroid/gradle/libs.versions.toml"))
        }
    }
}

// -PsnapbugSdkVersion=<version> builds against that SDK from Maven Central instead —
// what an outside developer gets (.github/workflows/samples_published.yml).
if (providers.gradleProperty("snapbugSdkVersion").orNull == null) {
    includeBuild("../../SnapbugAndroid") {
        dependencySubstitution {
            substitute(module("ai.snapbug:snapbug-core")).using(project(":snapbug"))
        }
    }
}
