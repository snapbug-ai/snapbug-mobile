plugins {
    id("snapbug.android.library")
    id("snapbug.publish")
}

android {
    namespace = "io.snapbug.sdk.grpc"
}


dependencies {
    api(projects.grpc.grpcInterceptorBase)

    implementation(libs.grpc.android)
    implementation(libs.protobuf.util)
}


mavenPublishing {
    coordinates(
        groupId = project.property("snapbugGroupId") as String,
        artifactId = "snapbug-grpc-interceptor",
        version = project.property("snapbugVersion.snapbug-grpc-interceptor") as String
    )
}
