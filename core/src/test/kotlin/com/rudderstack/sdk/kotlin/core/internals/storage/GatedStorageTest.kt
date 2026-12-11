package com.rudderstack.sdk.kotlin.core.internals.storage

import com.rudderstack.sdk.kotlin.core.internals.platform.PlatformType
import com.rudderstack.sdk.kotlin.core.internals.utils.empty
import io.mockk.mockk
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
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

    private fun serverStore() = BasicStorage(
        writeKey = WRITE_KEY,
        platformType = PlatformType.Server,
        logger = mockk(relaxed = true),
        storageDirectory = directory,
    )
}
