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
