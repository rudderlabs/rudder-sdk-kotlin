package com.rudderstack.sdk.kotlin.core

import com.rudderstack.sdk.kotlin.core.internals.logger.Logger
import com.rudderstack.sdk.kotlin.core.internals.logger.LoggerAnalytics
import com.rudderstack.sdk.kotlin.core.internals.models.SourceConfig
import com.rudderstack.sdk.kotlin.core.internals.storage.LibraryVersion
import com.rudderstack.sdk.kotlin.core.internals.storage.Storage
import com.rudderstack.sdk.kotlin.core.internals.storage.StorageKeys
import com.rudderstack.sdk.kotlin.core.internals.storage.inmemory.provideInMemoryStorage
import com.rudderstack.sdk.kotlin.core.internals.utils.RunningWriteKeys
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.spyk
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

private const val DUPLICATE_ERROR = "An instance for this write key already runs in this process"
private const val SLOW_ROLLOVER_MS = 100L

class DuplicateInstanceTest {

    private val testDispatcher = StandardTestDispatcher()
    private val instances = mutableListOf<MockedInstance>()
    private var failNextStart = false
    private var nextStorage: (() -> Storage)? = null

    @BeforeEach
    fun setup() {
        mockkObject(LoggerAnalytics)
        mockkStatic(::provideAnalyticsConfiguration)
        every { provideAnalyticsConfiguration(any(), any()) } answers { MockedInstance().also { instances += it }.configuration }
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @ParameterizedTest
    @EnumSource(StorageType::class)
    fun `given a running instance for a write key, when a second instance is created for it, then only the first stores events`(
        storageType: StorageType
    ) {
        val writeKey = uniqueWriteKey()
        val first = Analytics(configuration(writeKey, storageType))

        val second = Analytics(configuration(writeKey, storageType))
        second.track("second-event")
        second.shutdown()
        val third = Analytics(configuration(writeKey, storageType))
        first.track("first-event")
        processEvents(first)

        assertFalse(first.isAnalyticsShutdown)
        assertTrue(second.isAnalyticsShutdown)
        assertTrue(third.isAnalyticsShutdown, "A refused instance must not free the write key")
        assertEquals(0, instances[0].duplicateErrors())
        assertEquals(1, instances[1].duplicateErrors())
        coVerify(exactly = 0) { instances[1].storage.write(any(), any<String>()) }
        coVerify(exactly = 1) { instances[0].storage.write(StorageKeys.EVENT, match<String> { it.contains("first-event") }) }
    }

    @Test
    fun `given the running instance shuts down, when a new instance is created for its write key, then the new instance starts`() {
        val writeKey = uniqueWriteKey()
        Analytics(configuration(writeKey)).shutdown()

        val next = Analytics(configuration(writeKey))

        assertFalse(next.isAnalyticsShutdown)
        assertEquals(0, instances[1].duplicateErrors())
    }

    @Test
    fun `given an instance whose start fails, when a new instance is created for its write key, then the new instance starts`() {
        val writeKey = uniqueWriteKey()
        failNextStart = true
        assertThrows<IllegalStateException> { Analytics(configuration(writeKey)) }

        val next = Analytics(configuration(writeKey))

        assertFalse(next.isAnalyticsShutdown)
        assertEquals(0, instances[1].duplicateErrors())
    }

    @Test
    fun `given a running and a refused instance for a write key, when a wrapper looks up the write key, then it finds only the running instance while it runs`() {
        val writeKey = uniqueWriteKey()
        assertNull(RunningWriteKeys.find(writeKey))

        val running = Analytics(configuration(writeKey))
        Analytics(configuration(writeKey))
        assertSame(running, RunningWriteKeys.find(writeKey))

        running.shutdown()
        assertNull(RunningWriteKeys.find(writeKey))
    }

    @Test
    fun `given a platform type, when its core start completes, then a wrapper finds it only after the platform type marks it started`() {
        val writeKey = uniqueWriteKey()
        val platform = object : Analytics(configuration(writeKey), MockedInstance().also { instances += it }.configuration) {}
        assertNull(RunningWriteKeys.find(writeKey))

        RunningWriteKeys.markStarted(platform)

        assertSame(platform, RunningWriteKeys.find(writeKey))
    }

    @Test
    fun `given instances with different write keys, when they are created, then all of them start`() {
        val differentKeys = List(3) { Analytics(configuration(uniqueWriteKey())) }

        differentKeys.forEach { assertFalse(it.isAnalyticsShutdown) }
        instances.forEach { assertEquals(0, it.duplicateErrors()) }
    }

    @Nested
    inner class GivenAnInstanceThatShutDownAndStillClosesItsStore {

        @Test
        fun `when a new instance is created for its write key at once, then it starts with the old identity and writes only after the close`() {
            val writeKey = uniqueWriteKey()
            val old = Analytics(configuration(writeKey))
            val oldStoreWrite = holdEventWrites(instances[0])
            old.identify("old-user")
            old.track("old-event")
            old.shutdown()

            val next = Analytics(configuration(writeKey))
            next.track("next-event")
            testDispatcher.scheduler.runCurrent()

            assertSame(next, RunningWriteKeys.find(writeKey))
            assertEquals("old-user", next.userId)
            verify(exactly = 0) { instances[0].storage.close() }
            coVerify(exactly = 0) { instances[1].storage.write(any(), any<String>()) }
            oldStoreWrite.complete(Unit)
            testDispatcher.scheduler.runCurrent()
            coVerifyOrder {
                instances[0].storage.write(StorageKeys.EVENT, match<String> { it.contains("old-event") })
                instances[0].storage.close()
                instances[1].storage.write(StorageKeys.EVENT, match<String> { it.contains("next-event") })
            }
        }

        @Test
        fun `when a new instance uses a different store for the write key, then it reads its own user and not the closing user`() {
            val writeKey = uniqueWriteKey()
            nextStorage = { spyk(provideInMemoryStorage(writeKey, mockk(relaxed = true))) }
            val inMemory = Analytics(configuration(writeKey, StorageType.IN_MEMORY))
            inMemory.identify("memory-user")
            inMemory.shutdown()
            nextStorage = {
                mockk<Storage>(relaxed = true).also {
                    every { it.readString(StorageKeys.USER_ID, defaultVal = any()) } returns "disk-user"
                }
            }

            val onDisk = Analytics(configuration(writeKey, StorageType.FILE))

            assertEquals("disk-user", onDisk.userId)
        }

        @Test
        fun `when the next instance also shuts down before the close, then a third instance writes only after both closes`() {
            val writeKey = uniqueWriteKey()
            val old = Analytics(configuration(writeKey))
            val oldStoreWrite = holdEventWrites(instances[0])
            old.track("old-event")
            old.shutdown()
            Analytics(configuration(writeKey)).shutdown()

            val last = Analytics(configuration(writeKey))
            last.track("last-event")
            testDispatcher.scheduler.runCurrent()

            assertSame(last, RunningWriteKeys.find(writeKey))
            verify(exactly = 0) { instances[1].storage.close() }
            coVerify(exactly = 0) { instances[2].storage.write(any(), any<String>()) }
            oldStoreWrite.complete(Unit)
            testDispatcher.scheduler.runCurrent()
            coVerifyOrder {
                instances[0].storage.close()
                instances[1].storage.close()
                instances[2].storage.write(StorageKeys.EVENT, match<String> { it.contains("last-event") })
            }
        }

        @Test
        fun `when the next instance resets the user and shuts down before the close, then it saves the reset before its own close`() {
            val writeKey = uniqueWriteKey()
            val old = Analytics(configuration(writeKey))
            val oldStoreWrite = holdEventWrites(instances[0])
            old.track("old-event")
            old.shutdown()

            val next = Analytics(configuration(writeKey))
            testDispatcher.scheduler.runCurrent()
            next.reset()
            next.shutdown()
            testDispatcher.scheduler.runCurrent()
            oldStoreWrite.complete(Unit)
            testDispatcher.scheduler.runCurrent()

            coVerifyOrder {
                instances[0].storage.close()
                instances[1].storage.remove(StorageKeys.USER_ID)
                instances[1].storage.close()
            }
        }

        @Test
        fun `when the next instance resets and then identifies while it waits, then the store keeps the identified user`() {
            val writeKey = uniqueWriteKey()
            val old = Analytics(configuration(writeKey))
            val oldStoreWrite = holdEventWrites(instances[0])
            old.track("old-event")
            old.shutdown()
            val next = Analytics(configuration(writeKey))
            testDispatcher.scheduler.runCurrent()
            // Identity jobs get their own scheduler, so the identify job can start after the store is free but before the reset resumes.
            val identityDispatcher = StandardTestDispatcher()
            every { instances[1].configuration.keyValueStorageDispatcher } returns identityDispatcher

            next.reset()
            identityDispatcher.scheduler.runCurrent()
            next.identify("second-user")
            oldStoreWrite.complete(Unit)
            testDispatcher.scheduler.runCurrent()
            identityDispatcher.scheduler.runCurrent()

            coVerifyOrder {
                instances[1].storage.remove(StorageKeys.USER_ID)
                instances[1].storage.write(StorageKeys.USER_ID, "second-user")
            }
        }

        @Test
        fun `when its write queue still holds events at the shutdown, then it stores them before it closes the store`() {
            val analytics = Analytics(configuration(uniqueWriteKey()))
            coEvery { instances[0].storage.rollover() } coAnswers { delay(SLOW_ROLLOVER_MS) }

            listOf("first-event", "last-event").forEach { analytics.track(it) }
            analytics.shutdown()
            testDispatcher.scheduler.advanceUntilIdle()

            coVerifyOrder {
                instances[0].storage.write(StorageKeys.EVENT, match<String> { it.contains("first-event") })
                instances[0].storage.write(StorageKeys.EVENT, match<String> { it.contains("last-event") })
                instances[0].storage.close()
            }
        }

        // The old instance cannot close its store until the returned job completes, because shutdown first stores the queued events.
        private fun holdEventWrites(instance: MockedInstance) = CompletableDeferred<Unit>().also { release ->
            coEvery { instance.storage.write(StorageKeys.EVENT, any<String>()) } coAnswers { release.await() }
        }
    }

    private fun processEvents(analytics: Analytics) {
        testDispatcher.scheduler.runCurrent()
        analytics.sourceConfigState.dispatch(
            SourceConfig.UpdateAction(SourceConfig(source = SourceConfig.initialState().source.copy(isSourceEnabled = false)))
        )
    }

    private fun configuration(writeKey: String, storageType: StorageType = StorageType.FILE) =
        Configuration(writeKey = writeKey, dataPlaneUrl = "<data_plane_url>", storageType = storageType)


    private inner class MockedInstance {
        val storage: Storage = nextStorage?.invoke()?.also { nextStorage = null } ?: mockk(relaxed = true)
        val logger: Logger = mockk(relaxed = true)
        val configuration: AnalyticsConfiguration = mockk(relaxed = true)
        private val job = SupervisorJob()

        init {
            every { storage.readString(StorageKeys.ANONYMOUS_ID, defaultVal = any()) } returns ANONYMOUS_ID
            if (failNextStart) {
                failNextStart = false
                every { storage.getLibraryVersion() } throws IllegalStateException("storage failed")
            } else every { storage.getLibraryVersion() } returns object : LibraryVersion {
                override fun getLibraryName(): String = "com.rudderstack.kotlin.sdk"
                override fun getVersionName(): String = "1.0.0"
            }
            configuration.apply {
                every { logger } returns this@MockedInstance.logger
                every { storage } returns this@MockedInstance.storage
                every { analyticsScope } returns CoroutineScope(job + testDispatcher)
                every { analyticsDispatcher } returns testDispatcher
                every { fileStorageDispatcher } returns testDispatcher
                every { keyValueStorageDispatcher } returns testDispatcher
                every { networkDispatcher } returns testDispatcher
                every { analyticsJob } returns job
            }
        }

        fun duplicateErrors(): Int {
            val messages = mutableListOf<String>()
            verify(atLeast = 0) { logger.error(capture(messages), any()) }
            return messages.count { it.contains(DUPLICATE_ERROR) }
        }
    }
}
