import com.android.build.gradle.LibraryExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.getByType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

/**
 * Every PocketMind library module: Kotlin Multiplatform with an Android target, plus the
 * iOS targets when `pocketmind.ios=true` (Kotlin/Native Apple targets need Xcode installed).
 * Namespace: com.akash.pocketmind.<module name without dashes>.
 */
class KmpLibraryPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("org.jetbrains.kotlin.multiplatform")
        pluginManager.apply("com.android.library")

        val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")
        val iosEnabled = providers.gradleProperty("pocketmind.ios").orNull == "true"

        extensions.configure<KotlinMultiplatformExtension> {
            androidTarget {
                compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
            }
            if (iosEnabled) {
                iosArm64()
                iosSimulatorArm64()
            }
            applyDefaultHierarchyTemplate()
            compilerOptions {
                freeCompilerArgs.addAll("-Xexpect-actual-classes")
            }
            sourceSets.getByName("commonTest").dependencies {
                implementation(kotlin("test"))
                implementation(libs.findLibrary("coroutines-test").get())
                implementation(libs.findLibrary("turbine").get())
            }
            sourceSets.getByName("androidUnitTest").dependencies {
                implementation(libs.findLibrary("junit").get())
            }
        }

        extensions.configure<LibraryExtension> {
            namespace = "com.akash.pocketmind." + name.replace("-", "")
            compileSdk = 36
            defaultConfig {
                minSdk = 28
                testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
                ndk { abiFilters += "arm64-v8a" }
            }
            compileOptions {
                sourceCompatibility = JavaVersion.VERSION_17
                targetCompatibility = JavaVersion.VERSION_17
            }
            testOptions.unitTests.isReturnDefaultValues = true
        }
    }
}
