plugins {
    id("snapbug.android.library")
    id("snapbug.publish")
}


android {
    namespace = "io.snapbug.sdk.grpc.base"
}


dependencies {
    implementation(projects.snapbug)
    implementation(projects.snapbug)

    implementation(platform(libs.kotlinx.coroutines.bom))
    implementation(libs.kotlinx.coroutines.core)

    implementation(libs.grpc.android)

    testImplementation(libs.junit)
    testImplementation(libs.grpc.inprocess)
    testImplementation(libs.grpc.stub)
}


mavenPublishing {
    coordinates(
        groupId = project.property("snapbugGroupId") as String,
        artifactId = "snapbug-grpc-interceptor-base",
        version = project.property("snapbugVersion.snapbug-grpc-interceptor-base") as String
    )
}
