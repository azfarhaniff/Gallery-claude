package com.azfar.gallery.domain

import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay

/** Coalesces bursts of sync requests and guarantees only one sync runs at a time. */
class SyncQueue(private val debounceMillis: Long = 400) {
    private val signal = Channel<Unit>(Channel.CONFLATED)
    private val full = AtomicBoolean(false)

    fun request(forceFull: Boolean = false) {
        if (forceFull) full.set(true)
        signal.trySend(Unit)
    }

    /** Call from exactly one coroutine. A failed forced-full request stays pending. */
    suspend fun consume(run: suspend (forceFull: Boolean) -> Boolean) {
        for (ignored in signal) {
            delay(debounceMillis)
            signal.tryReceive()
            val forceFull = full.getAndSet(false)
            if (!run(forceFull) && forceFull) full.set(true)
        }
    }
}
