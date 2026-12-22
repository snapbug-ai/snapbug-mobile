plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.compose.multiplatform) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.kotlin.multiplatform.library) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.vanniktech.maven.publish) apply false
    alias(libs.plugins.protobuf) apply false
}

// Kotlin/Wasm toolchain (Node.js, Yarn, Binaryen, D8) normally registers its
// download repositories per-project, which FAIL_ON_PROJECT_REPOS rejects.
// Null out downloadBaseUrl so the plugin skips that registration — the same
// distributions resolve through the ivy repos declared in settings.gradle.kts.
rootProject.plugins.withType<org.jetbrains.kotlin.gradle.targets.wasm.nodejs.WasmNodeJsPlugin> {
    rootProject.the<org.jetbrains.kotlin.gradle.targets.wasm.nodejs.WasmNodeJsEnvSpec>()
        .downloadBaseUrl.set(null as String?)
}
rootProject.plugins.withType<org.jetbrains.kotlin.gradle.targets.wasm.yarn.WasmYarnPlugin> {
    rootProject.the<org.jetbrains.kotlin.gradle.targets.wasm.yarn.WasmYarnRootEnvSpec>()
        .downloadBaseUrl.set(null as String?)
}
rootProject.plugins.withType<org.jetbrains.kotlin.gradle.targets.wasm.binaryen.BinaryenPlugin> {
    rootProject.the<org.jetbrains.kotlin.gradle.targets.wasm.binaryen.BinaryenEnvSpec>()
        .downloadBaseUrl.set(null as String?)
}
rootProject.plugins.withType<org.jetbrains.kotlin.gradle.targets.wasm.d8.D8Plugin> {
    rootProject.the<org.jetbrains.kotlin.gradle.targets.wasm.d8.D8EnvSpec>()
        .downloadBaseUrl.set(null as String?)
}

// Kotlin floor for consumers. The SDK is compiled by its own Kotlin (see libs.versions.toml), but
// its metadata and the stdlib it pulls in must stay readable by the app's compiler, and React
// Native 0.86 / Expo / Flutter templates still build with Kotlin 2.1.x — a compiler reads metadata
// at most one minor ahead, so a 2.4 stdlib in the graph fails their build with "incompatible
// version of Kotlin". Raise only together with those templates; transitive deps count too
// (Ktor 3.4 alone drags stdlib 2.3).
val consumerKotlin = org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_1
val consumerCoroutines = "1.8.1"
subprojects {
    // AGP 9's built-in Kotlin registers the extension only once com.android.library is applied.
    listOf("org.jetbrains.kotlin.multiplatform", "com.android.library").forEach { id ->
        pluginManager.withPlugin(id) {
            extensions.findByType<org.jetbrains.kotlin.gradle.dsl.KotlinProjectExtension>()
                ?.coreLibrariesVersion = "2.1.20"
        }
    }
    // Only the JVM/Android output is read by a foreign compiler. Kotlin/Wasm and Native klibs are
    // tied to the compiler's own stdlib ABI and are consumed by Kotlin of our version anyway.
    tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile>().configureEach {
        compilerOptions {
            languageVersion.set(consumerKotlin)
            apiVersion.set(consumerKotlin)
        }
    }
    // kotlin.time.Clock/Instant: in stdlib since 2.1.20, stable only since 2.3 — and common
    // metadata compiles against the 2.1.20 stdlib too.
    tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask<*>>().configureEach {
        compilerOptions.optIn.add("kotlin.time.ExperimentalTime")
    }
    // Hosts may pin an older kotlinx-coroutines on their runtime classpath (some force 1.8.1:
    // their own SDKs break on 1.9+). Compiling JVM/Android output against 1.10 binds calls to
    // 1.9+ signatures — limitedParallelism(1) becomes limitedParallelism$default(Int, String?) and
    // the host crashes with NoSuchMethodError at Snapbug.start. Native/Wasm klibs keep 1.10.
    configurations.matching { c ->
        listOf("wasm", "ios", "native", "metadata").none { c.name.contains(it, ignoreCase = true) }
    }.configureEach {
        resolutionStrategy.eachDependency {
            if (requested.group == "org.jetbrains.kotlinx" && requested.name.startsWith("kotlinx-coroutines")) {
                useVersion(consumerCoroutines)
            }
        }
    }
    configurations.matching { it.name.contains("wasm", ignoreCase = true) }.configureEach {
        resolutionStrategy.eachDependency {
            if (requested.group == "org.jetbrains.kotlin" &&
                (requested.name.startsWith("kotlin-stdlib") || requested.name.startsWith("kotlin-test"))
            ) {
                useVersion(libs.versions.kotlin.get())
            }
        }
    }
}

tasks.register<Exec>("n2nAndroidDebug") {
    group = "verification"
    description = "Runs Android n-to-n tests against the local Snapbug CLI harness."
    workingDir = rootDir
    commandLine("bash", "$rootDir/scripts/run-n2n-android.sh")
}

// -Psnapbug.publish.androidOnly=true: a release for Android consumers alone, to fit Central's monthly file
// limit (iOS klibs are about half of every release). The KMP root and the Android publication ship; the root's
// metadata still lists the other targets, so KMP iOS/wasm/jvm consumers can't resolve this version from Maven.
// iOS apps take the SDK from the SPM release, which doesn't go through Central.
if (providers.gradleProperty("snapbug.publish.androidOnly").orNull == "true") {
    val nonAndroidTarget = Regex("^(ios|macos|tvos|watchos|linux|mingw|wasm|js|jvm).*")
    subprojects {
        tasks.withType<org.gradle.api.publish.maven.tasks.AbstractPublishToMaven>().configureEach {
            onlyIf("snapbug.publish.androidOnly skips non-Android KMP targets") {
                !nonAndroidTarget.matches((it as org.gradle.api.publish.maven.tasks.AbstractPublishToMaven).publication.name)
            }
        }
    }
}
