plugins { id("pocketmind.kmp.library") }

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":inference-api"))
            implementation(project(":core-common"))
        }
        commonTest.dependencies { implementation(project(":inference-testing")) }
        androidInstrumentedTest.dependencies {
            implementation(libs.androidx.test.runner)
            implementation(libs.androidx.test.ext.junit)
            implementation(libs.coroutines.test)
            implementation(kotlin("test"))
        }
    }
}

android {
    defaultConfig {
        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_STL=c++_shared", "-DCMAKE_BUILD_TYPE=Release")
            }
        }
    }
    ndkVersion = "29.0.14206865"
    externalNativeBuild {
        cmake {
            path = file("src/androidMain/cpp/CMakeLists.txt")
            version = "3.31.6"
        }
    }
}

// iOS: cinterop to llama.h (headers from the pinned submodule). Only when Xcode is available.
if (providers.gradleProperty("pocketmind.ios").orNull == "true") {
    kotlin {
        targets.withType<org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget>().configureEach {
            compilations.getByName("main").cinterops.create("llama") {
                definitionFile.set(project.file("src/nativeInterop/cinterop/llama.def"))
                includeDirs(
                    project.file("third_party/llama.cpp/include"),
                    project.file("third_party/llama.cpp/ggml/include"),
                )
            }
        }
    }
}
