package com.rudderstack.sdk.kotlin.core.internals.storage

import kotlinx.coroutines.Job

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

    override suspend fun write(key: StorageKeys, value: Boolean) {
        storeReady.join()
        storage.write(key, value)
    }

    override suspend fun write(key: StorageKeys, value: Int) {
        storeReady.join()
        storage.write(key, value)
    }

    override suspend fun write(key: StorageKeys, value: Long) {
        storeReady.join()
        storage.write(key, value)
    }

    override suspend fun write(key: StorageKeys, value: String) {
        storeReady.join()
        storage.write(key, value)
    }

    override suspend fun remove(key: StorageKeys) {
        storeReady.join()
        storage.remove(key)
    }

    override suspend fun rollover() {
        storeReady.join()
        storage.rollover()
    }
}
