rootProject.name = "Snapbug-Sample-App"

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    // PREFER_SETTINGS, not FAIL_ON_PROJECT_REPOS: settings still wins — a repository
    // declared by a project is ignored — but a plugin declaring one is no longer a hard
    // build failure. The Kotlin plugin registers two of its own this way, and under
    // FAIL_ON_PROJECT_REPOS each was fatal: Binaryen from `kotlinWasmBinaryenSetup` (the
    // wasm *production* optimiser) made `:sample-web:wasmJsBrowserDistribution`
    // unbuildable, and Node.js from `kotlinWasmNodeJsSetup` broke `allTests` along with
    // every wasmJs *test* task — "repository 'Distributions at ...' was added by unknown
    // code". Pre-declaring them below does not help, because the mode rejects the plugin's
    // declaration rather than deduplicating it.
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        google()
        mavenCentral()
        mavenLocal()

        // Kotlin/Wasm toolchain distributions (Node.js, Yarn, Binaryen, D8) —
        // the Kotlin plugin normally adds these per-project, which
        // FAIL_ON_PROJECT_REPOS rejects; declare them here instead.
        exclusiveContent {
            forRepository {
                ivy("https://nodejs.org/dist/") {
                    name = "Node Distributions at https://nodejs.org/dist"
                    patternLayout { artifact("v[revision]/[artifact](-v[revision]-[classifier]).[ext]") }
                    metadataSources { artifact() }
                    content { includeModule("org.nodejs", "node") }
                }
            }
            filter { includeGroup("org.nodejs") }
        }
        exclusiveContent {
            forRepository {
                ivy("https://github.com/yarnpkg/yarn/releases/download") {
                    name = "Yarn Distributions at https://github.com/yarnpkg/yarn/releases/download"
                    patternLayout { artifact("v[revision]/[artifact](-v[revision]).[ext]") }
                    metadataSources { artifact() }
                    content { includeModule("com.yarnpkg", "yarn") }
                }
            }
            filter { includeGroup("com.yarnpkg") }
        }
        exclusiveContent {
            forRepository {
                ivy("https://github.com/WebAssembly/binaryen/releases/download") {
                    name = "Binaryen Distributions at https://github.com/WebAssembly/binaryen/releases/download"
                    patternLayout { artifact("version_[revision]/[module]-version_[revision]-[classifier].[ext]") }
                    metadataSources { artifact() }
                    content { includeModule("com.github.webassembly", "binaryen") }
                }
            }
            filter { includeGroup("com.github.webassembly") }
        }
        exclusiveContent {
            forRepository {
                ivy("https://storage.googleapis.com/chromium-v8/official/canary") {
                    name = "D8 Distributions at https://storage.googleapis.com/chromium-v8/official/canary"
                    patternLayout { artifact("[artifact]-[revision].[ext]") }
                    metadataSources { artifact() }
                    content { includeModule("google.d8", "v8") }
                }
            }
            filter { includeGroup("google.d8") }
        }
    }
}

// samples/android and samples/web are standalone builds that include this one.
include(":annotation")
include(":report")
include(":snapbug")
include(":snapbug-no-op")
include(":network:okhttp-interceptor")
include(":network:okhttp-interceptor-no-op")
include(":grpc:grpc-interceptor")
include(":grpc:grpc-interceptor-base")
include(":grpc:grpc-interceptor-lite")
include(":network:apollo-interceptor")
include(":network:apollo-interceptor-no-op")
//include(":datastores")
//include(":datastores-no-op")
include(":database:room")
include(":database:room-no-op")
//include(":files")
//include(":files-no-op")
//include(":sharedprefs")
//include(":sharedprefs-no-op")
include(":database:room3")
include(":database:room3-no-op")
//include(":tables")
//include(":tables-no-op")
include(":transport-webrtc")
include(":transport-webrtc-no-op")
include(":snapbug-all")
include(":snapbug-all-no-op")
include(":snapbug-lite")

includeBuild("build-logic")

