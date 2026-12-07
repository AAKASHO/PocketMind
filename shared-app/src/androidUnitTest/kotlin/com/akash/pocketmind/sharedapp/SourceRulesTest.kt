package com.akash.pocketmind.sharedapp

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Enforces two design rules by scanning the source tree (design §5, §7):
 * 1. Network APIs appear only in :modelmanager (model downloads). No analytics, no cloud calls.
 * 2. commonMain code uses no java.* / android.* APIs.
 */
class SourceRulesTest {
    private val root: File = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "settings.gradle.kts").exists() }

    private fun kotlinSources(): Sequence<File> = root.walkTopDown()
        .onEnter { it.name !in setOf("build", ".gradle", "third_party", ".git", "build-logic", ".cxx", ".kotlin") }
        .filter { it.isFile && (it.extension == "kt" || it.extension == "swift") && "/src/" in it.path && "Test" !in it.path }

    @Test
    fun networkApis_onlyInModelManager() {
        val forbidden = listOf("java.net.", "HttpURLConnection", "NSURLSession", "okhttp", "io.ktor", "URLSession(", "Socket(")
        val offenders = kotlinSources()
            .filter { !it.path.contains("/modelmanager/") }
            .filter { file -> file.readText().let { text -> forbidden.any { it in text } } }
            .map { it.relativeTo(root).path }
            .toList()
        assertTrue("Network code outside :modelmanager: $offenders", offenders.isEmpty())
    }

    @Test
    fun commonMain_usesNoJavaOrAndroidApis() {
        val offenders = kotlinSources()
            .filter { "/commonMain/" in it.path }
            .filter { file -> file.readLines().any { it.startsWith("import java.") || it.startsWith("import android.") } }
            .map { it.relativeTo(root).path }
            .toList()
        assertTrue("java./android. imports in commonMain: $offenders", offenders.isEmpty())
    }
}
