package hk.nextbus.data

import kotlin.time.Duration
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async

/**
 * One call per key at a time, and none while the last answer is younger than [freshFor].
 *
 * A call belongs to everyone waiting on it: one caller leaving does not cancel it, the last one does.
 */
internal class Coalescer<K : Any, V : Any>(
    private val scope: CoroutineScope,
    private val freshFor: Duration,
    /** An answer this rejects is handed to its waiters and then forgotten. */
    private val keep: (V) -> Boolean,
) {
    private inner class Entry(val call: Deferred<V>) {
        var waiters = 0
        var answeredAt: TimeMark? = null
    }

    private val entries = HashMap<K, Entry>()

    suspend fun get(key: K, call: suspend () -> V): V {
        val entry = synchronized(entries) {
            entries.values.removeAll { it.answeredAt?.let { at -> at.elapsedNow() >= freshFor } == true }
            entries.getOrPut(key) { Entry(scope.async(start = CoroutineStart.LAZY) { call() }) }
                .also { it.waiters++ }
        }
        var answer: V? = null
        try {
            return entry.call.await().also { answer = it }
        } finally {
            synchronized(entries) {
                entry.waiters--
                val answered = answer
                if (answered != null && keep(answered)) {
                    if (entry.answeredAt == null) entry.answeredAt = TimeSource.Monotonic.markNow()
                } else if (answered != null || (entry.waiters == 0 && entry.answeredAt == null)) {
                    entry.call.cancel()
                    if (entries[key] === entry) entries.remove(key)
                }
            }
        }
    }
}
