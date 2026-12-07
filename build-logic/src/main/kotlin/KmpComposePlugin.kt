import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.getByType
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

/** A KMP library with Compose Multiplatform UI (design system and feature modules). */
class KmpComposePlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("pocketmind.kmp.library")
        pluginManager.apply("org.jetbrains.compose")
        pluginManager.apply("org.jetbrains.kotlin.plugin.compose")

        val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")
        extensions.configure<KotlinMultiplatformExtension> {
            sourceSets.getByName("commonMain").dependencies {
                listOf(
                    "compose-runtime", "compose-foundation", "compose-ui", "compose-material3",
                    "lifecycle-viewmodel-compose", "lifecycle-runtime-compose",
                    "koin-core", "koin-compose", "koin-compose-viewmodel",
                ).forEach { implementation(libs.findLibrary(it).get()) }
            }
        }
    }
}
