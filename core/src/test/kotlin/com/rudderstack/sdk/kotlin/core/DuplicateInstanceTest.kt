package com.rudderstack.sdk.kotlin.core

import com.rudderstack.sdk.kotlin.core.internals.logger.Logger
import com.rudderstack.sdk.kotlin.core.internals.logger.LoggerAnalytics
import com.rudderstack.sdk.kotlin.core.internals.models.SourceConfig
import com.rudderstack.sdk.kotlin.core.internals.statemanagement.State
import com.rudderstack.sdk.kotlin.core.internals.storage.LibraryVersion
import com.rudderstack.sdk.kotlin.core.internals.storage.Storage
import com.rudderstack.sdk.kotlin.core.internals.storage.StorageKeys
import com.rudderstack.sdk.kotlin.core.internals.utils.DateTimeUtils
import com.rudderstack.sdk.kotlin.core.internals.utils.RunningWriteKeys
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import io.mockk.verifyOrder
import com.rudderstack.sdk.kotlin.core.internals.plugins.Plugin
import kotlinx.coroutines.CoroutineScope
import kotlin.concurrent.thread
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
// The bit that tells the generated constructor to use the default for its third parameter.
private const val USER_IDENTITY_DEFAULT_MASK = 0b100
private const val CALL_TIME = "2026-12-10T10:00:00.000Z"
private const val REPLAY_TIME = "2026-12-10T10:00:30.000Z"
private const val SLOW_ROLLOVER_MS = 100L

class DuplicateInstanceTest {

    private val testDispatcher = StandardTestDispatcher()
    private val instances = mutableListOf<MockedInstance>()
    private var failNextStart = false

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
    fun `given a platform module built against the old constructor, when it creates an instance through it, then the instance starts`() {
        val writeKey = uniqueWriteKey()
        val oldDefaultsConstructor = Analytics::class.java.getDeclaredConstructor(
            Configuration::class.java,
            AnalyticsConfiguration::class.java,
            State::class.java,
            Int::class.javaPrimitiveType,
            Class.forName("kotlin.jvm.internal.DefaultConstructorMarker"),
        ).apply { isAccessible = true }

        val analytics = oldDefaultsConstructor.newInstance(
            configuration(writeKey), MockedInstance().also { instances += it }.configuration, null, USER_IDENTITY_DEFAULT_MASK, null
        )

        assertEquals(ANONYMOUS_ID, analytics.anonymousId)
        assertSame(analytics, RunningWriteKeys.find(writeKey))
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
        fun `when a new instance is created for its write key at once, then the new instance uses the store only after the close`() {
            val writeKey = uniqueWriteKey()
            val old = Analytics(configuration(writeKey))
            old.identify("old-user")
            old.shutdown()
            mockkObject(DateTimeUtils)
            every { DateTimeUtils.now() } returns CALL_TIME

            val next = Analytics(configuration(writeKey))
            next.track("next-event")

            assertSame(next, RunningWriteKeys.find(writeKey))
            assertNull(next.userId)
            verify(exactly = 0) { instances[1].configuration.storage }
            every { DateTimeUtils.now() } returns REPLAY_TIME
            testDispatcher.scheduler.runCurrent()
            verifyOrder {
                instances[0].storage.close()
                instances[1].storage.readString(StorageKeys.ANONYMOUS_ID, any())
            }
            coVerify(exactly = 1) {
                instances[1].storage.write(
                    StorageKeys.EVENT,
                    match<String> { it.contains("next-event") && it.contains("\"originalTimestamp\":\"$CALL_TIME\"") }
                )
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

        @Test
        fun `when a plugin added while the new instance waits reads the anonymous ID on another thread at the start, then it gets the stored ID`() {
            val writeKey = uniqueWriteKey()
            Analytics(configuration(writeKey)).shutdown()
            val next = Analytics(configuration(writeKey))
            val reader = object : Plugin {
                override val pluginType = Plugin.PluginType.Utility
                override lateinit var analytics: Analytics
                var anonymousIdSeen: String? = null

                override fun setup(analytics: Analytics) {
                    super.setup(analytics)
                    thread { anonymousIdSeen = analytics.anonymousId }.join()
                }
            }

            next.add(reader)
            testDispatcher.scheduler.runCurrent()

            assertEquals(ANONYMOUS_ID, reader.anonymousIdSeen)
        }

        @Test
        fun `when the waiting instance shuts down before it starts, then the instance after it waits for it, and a running one refuses others`() {
            val writeKey = uniqueWriteKey()
            Analytics(configuration(writeKey)).shutdown()
            val waiting = Analytics(configuration(writeKey))
            val refused = Analytics(configuration(writeKey))
            waiting.track("waiting-event")
            waiting.shutdown()

            val last = Analytics(configuration(writeKey))
            assertSame(last, RunningWriteKeys.find(writeKey))
            testDispatcher.scheduler.runCurrent()

            assertTrue(refused.isAnalyticsShutdown)
            assertEquals(1, instances[2].duplicateErrors())
            assertTrue(waiting.isAnalyticsShutdown)
            assertFalse(last.isAnalyticsShutdown)
            coVerify(exactly = 1) { instances[1].storage.write(StorageKeys.EVENT, match<String> { it.contains("waiting-event") }) }
            verifyOrder {
                instances[0].storage.close()
                instances[1].storage.readString(StorageKeys.ANONYMOUS_ID, any())
                instances[1].storage.close()
                instances[3].storage.readString(StorageKeys.ANONYMOUS_ID, any())
            }
            assertSame(last, RunningWriteKeys.find(writeKey))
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
        val storage: Storage = mockk(relaxed = true)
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
