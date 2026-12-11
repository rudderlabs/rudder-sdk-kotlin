package com.rudderstack.sdk.kotlin.core.internals.storage

import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

/**
 * A [Storage] whose writes, removals, and rollovers wait until the store is free. Reads do not wait.
 */
internal class GatedStorage(private val storage: Storage, storeFree: Job) : Storage by storage {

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
