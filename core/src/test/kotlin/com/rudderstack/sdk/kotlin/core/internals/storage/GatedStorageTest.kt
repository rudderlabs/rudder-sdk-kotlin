package com.rudderstack.sdk.kotlin.core.internals.storage

import com.rudderstack.sdk.kotlin.core.internals.platform.PlatformType
import com.rudderstack.sdk.kotlin.core.internals.utils.empty
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

private const val WRITE_KEY = "gated-write-key"

class GatedStorageTest {

    @TempDir
    lateinit var directory: File

    @Test
    fun `given another server store changes the values file, when the store is free, then the gated store writes only after it reads the file again`() = runTest {
        val previousStore = serverStore()
        val storeFree = Job()
        val gatedStore = GatedStorage(serverStore(), storeFree)
        previousStore.write(StorageKeys.USER_ID, "previous-user")

        val write = launch { gatedStore.write(StorageKeys.TRAITS, "{}") }
        runCurrent()
        assertFalse(write.isCompleted)
        storeFree.complete()
        write.join()

        val storeOnDisk = serverStore()
        assertEquals("previous-user", gatedStore.readString(StorageKeys.USER_ID, String.empty()))
        assertEquals("previous-user", storeOnDisk.readString(StorageKeys.USER_ID, String.empty()))
        assertEquals("{}", storeOnDisk.readString(StorageKeys.TRAITS, String.empty()))
    }

    @Test
    fun `given a store job with two store calls, when a shutdown waits for gated writes between the calls, then it waits for the whole job`() = runTest {
        val storeFree = Job()
        val gatedStore = GatedStorage(mockk(relaxed = true), storeFree)
        val betweenCalls = CompletableDeferred<Unit>()
        gatedStore.launchWrite(this, StandardTestDispatcher(testScheduler)) {
            gatedStore.write(StorageKeys.ANONYMOUS_ID, "new-anonymous-id")
            betweenCalls.await()
            gatedStore.remove(StorageKeys.USER_ID)
        }
        storeFree.complete()
        runCurrent()

        val shutdownWait = launch { gatedStore.awaitWaitingWrites() }
        runCurrent()
        assertFalse(shutdownWait.isCompleted)
        betweenCalls.complete(Unit)
        runCurrent()

        assertTrue(shutdownWait.isCompleted)
    }

    @Test
    fun `given a cancelled scope, when a store job is launched in it, then a shutdown does not wait for it`() = runTest {
        val gatedStore = GatedStorage(mockk(relaxed = true), Job())
        val cancelledScope = CoroutineScope(Job() + StandardTestDispatcher(testScheduler)).apply { cancel() }

        gatedStore.launchWrite(cancelledScope, StandardTestDispatcher(testScheduler)) { gatedStore.remove(StorageKeys.USER_ID) }
        val shutdownWait = launch { gatedStore.awaitWaitingWrites() }
        runCurrent()

        assertTrue(shutdownWait.isCompleted)
    }

    private fun serverStore() = BasicStorage(
        writeKey = WRITE_KEY,
        platformType = PlatformType.Server,
        logger = mockk(relaxed = true),
        storageDirectory = directory,
    )
}
