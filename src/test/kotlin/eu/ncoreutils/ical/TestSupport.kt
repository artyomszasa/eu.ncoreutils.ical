package eu.ncoreutils.ical

import org.junit.Assert.fail
import java.util.concurrent.atomic.AtomicReference

/**
 * Runs [block] on a daemon thread and fails the test if it does not return within [timeoutMs] (an endless loop) or if
 * it throws (the reader must never throw on malformed input: it reports the line through [ICalParser.onInvalid]).
 *
 * A runaway thread cannot be stopped; the endless loops in question grow a buffer, so it dies on its own
 * OutOfMemoryError shortly after (the uncaught exception is swallowed).
 */
internal fun <T> withinTimeout(timeoutMs: Long = 2_000, block: () -> T): T {
    val result = AtomicReference<Result<T>?>(null)
    val thread = Thread { result.set(runCatching(block)) }.apply {
        isDaemon = true
        setUncaughtExceptionHandler { _, _ -> }
        start()
        join(timeoutMs)
    }
    if (thread.isAlive) {
        fail("Did not return within $timeoutMs ms (endless loop)")
    }
    return result.get()!!.getOrElse { throw AssertionError("Threw $it", it) }
}
