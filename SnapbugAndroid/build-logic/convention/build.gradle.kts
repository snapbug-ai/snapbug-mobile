plugins {
    `kotlin-dsl`
}

group = "io.snapbug.buildlogic"

dependencies {
    implementation(libs.android.gradlePlugin)
    implementation(libs.kotlin.gradlePlugin)
    implementation(libs.vanniktech.mavenPublish.gradlePlugin)
}

gradlePlugin {
    plugins {
        register("snapbugAndroidLibrary") {
            id = "snapbug.android.library"
            implementationClass = "io.snapbug.buildlogic.SnapbugAndroidLibraryConventionPlugin"
        }
        register("snapbugKotlinMultiplatform") {
            id = "snapbug.kotlin.multiplatform"
            implementationClass = "io.snapbug.buildlogic.SnapbugKotlinMultiplatformConventionPlugin"
        }
        register("snapbugPublish") {
            id = "snapbug.publish"
            implementationClass = "io.snapbug.buildlogic.SnapbugPublishConventionPlugin"
        }
    }
}
