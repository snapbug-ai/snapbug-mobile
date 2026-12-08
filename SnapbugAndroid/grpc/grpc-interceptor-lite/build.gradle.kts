plugins {
    id("snapbug.android.library")
    id("snapbug.publish")
}


android {
    namespace = "io.snapbug.sdk.grpc.lite"
}


dependencies {
    api(projects.grpc.grpcInterceptorBase)

    implementation(libs.grpc.android)
    implementation(libs.gson)
}

mavenPublishing {
    coordinates(
        groupId = project.property("snapbugGroupId") as String,
        artifactId = "snapbug-grpc-interceptor-lite",
        version = project.property("snapbugVersion.snapbug-grpc-interceptor-lite") as String
    )
}
