package com.akash.pocketmind.corecommon

import kotlin.time.ExperimentalTime

/** Wall-clock time in epoch milliseconds. Injected so tests control time. */
fun interface AppClock {
    fun nowMillis(): Long

    companion object {
        @OptIn(ExperimentalTime::class)
        val System: AppClock = AppClock { kotlin.time.Clock.System.now().toEpochMilliseconds() }
    }
}

/** Small logger interface; Android logs to Logcat, iOS to NSLog, tests to nothing. */
interface AppLogger {
    fun info(tag: String, message: String)
    fun error(tag: String, message: String, throwable: Throwable? = null)

    companion object {
        val None: AppLogger = object : AppLogger {
            override fun info(tag: String, message: String) = Unit
            override fun error(tag: String, message: String, throwable: Throwable?) = Unit
        }
    }
}

/** Runs [block], turning exceptions (except cancellation) into a failed [Result]. */
suspend inline fun <T> runCatchingCancellable(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: Throwable) {
    Result.failure(e)
}
