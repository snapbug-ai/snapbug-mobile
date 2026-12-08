// Standalone build: open this folder in Android Studio directly.
// The SDK is built from local sources in ../../SnapbugAndroid (composite build),
// and versions come from SnapbugAndroid's catalog, so the sample always tracks the SDK.
rootProject.name = "sample-android-only"

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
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
            substitute(module("ai.snapbug:snapbug")).using(project(":snapbug-all"))
            substitute(module("ai.snapbug:snapbug-no-op")).using(project(":snapbug-all-no-op"))
            substitute(module("ai.snapbug:snapbug-lite")).using(project(":snapbug-lite"))
        }
    }
}
