rootProject.name = "RecorderApp"

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

includeBuild("../SnapbugAndroid") {
    dependencySubstitution {
        substitute(module("ai.snapbug:snapbug")).using(project(":snapbug-all"))
        substitute(module("ai.snapbug:snapbug-no-op")).using(project(":snapbug-all-no-op"))
        substitute(module("ai.snapbug:snapbug-core")).using(project(":snapbug"))
        substitute(module("ai.snapbug:snapbug-core-no-op")).using(project(":snapbug-no-op"))
        substitute(module("ai.snapbug:snapbug-annotation")).using(project(":annotation"))
        substitute(module("ai.snapbug:snapbug-transport-webrtc")).using(project(":transport-webrtc"))
    }
}

include(":composeApp")
include(":androidApp")
