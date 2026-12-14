package com.rudderstack.sdk.kotlin.core.internals.storage

import com.rudderstack.sdk.kotlin.core.internals.storage.inmemory.InMemoryStorage
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * A [Storage] whose writes, removals, and rollovers wait until the store is free. Reads do not wait.
 */
internal class GatedStorage(val storage: Storage, storeFree: Job) : Storage by storage {

    private val storeReady = Job().also { ready ->
        storeFree.invokeOnCompletion {
            try {
                // The server store keeps its own copy of the values, which the previous instance changed.
                (storage as? BasicStorage)?.reloadValues()
            } finally {
                ready.complete()
            }
        }
    }

    private val waitingWrites = MutableStateFlow(0)

    /**
     * Suspends until no write waits for the store, so a shutdown does not cancel a write that waits.
     */
    suspend fun awaitWaitingWrites() {
        waitingWrites.first { it == 0 }
    }

    private var lastLaunchedWrite: Job? = null

    /**
     * Launches [operation] in [scope] as one write, so a shutdown waits for all of it and not only for each store call in it.
     * Each write runs after the write launched before it, so the store keeps the order of the calls across the wait.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun launchWrite(scope: CoroutineScope, dispatcher: CoroutineDispatcher, operation: suspend () -> Unit): Job {
        // Counted from the launch; ATOMIC runs the finally block even when the scope is cancelled before the start.
        waitingWrites.update { it + 1 }
        synchronized(this) {
            val previousWrite = lastLaunchedWrite
            return scope.launch(dispatcher, start = CoroutineStart.ATOMIC) {
                try {
                    storeReady.join()
                    previousWrite?.join()
                    operation()
                } finally {
                    waitingWrites.update { it - 1 }
                }
            }.also { lastLaunchedWrite = it }
        }
    }

    override suspend fun write(key: StorageKeys, value: Boolean) = afterStoreFree { storage.write(key, value) }

    override suspend fun write(key: StorageKeys, value: Int) = afterStoreFree { storage.write(key, value) }

    override suspend fun write(key: StorageKeys, value: Long) = afterStoreFree { storage.write(key, value) }

    override suspend fun write(key: StorageKeys, value: String) = afterStoreFree { storage.write(key, value) }

    override suspend fun remove(key: StorageKeys) = afterStoreFree { storage.remove(key) }

    override suspend fun rollover() = afterStoreFree { storage.rollover() }

    private suspend fun afterStoreFree(operation: suspend () -> Unit) {
        waitingWrites.update { it + 1 }
        try {
            storeReady.join()
            operation()
        } finally {
            waitingWrites.update { it - 1 }
        }
    }
}

/**
 * Returns `true` when this store and [other] keep their data in the same place, so they hold the same user identity.
 */
internal fun Storage.sharesDataWith(other: Storage): Boolean {
    // An in-memory store belongs to one instance; two stores of one other class for one write key use the same files.
    val own = unwrapGate()
    return own !is InMemoryStorage && own::class == other.unwrapGate()::class
}

private fun Storage.unwrapGate(): Storage = (this as? GatedStorage)?.storage ?: this
