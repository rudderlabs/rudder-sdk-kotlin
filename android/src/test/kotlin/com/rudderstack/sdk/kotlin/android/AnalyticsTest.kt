@file:Suppress("DEPRECATION")

package com.rudderstack.sdk.kotlin.android

import android.app.Application
import com.rudderstack.sdk.kotlin.android.logger.AndroidLogger
import com.rudderstack.sdk.kotlin.android.models.reset.ResetEntries as AndroidResetEntries
import com.rudderstack.sdk.kotlin.android.models.reset.ResetOptions as AndroidResetOptions
import com.rudderstack.sdk.kotlin.android.plugins.DeviceInfoPlugin
import com.rudderstack.sdk.kotlin.android.plugins.SourceConfigRefreshPlugin
import com.rudderstack.sdk.kotlin.android.plugins.lifecyclemanagment.ActivityLifecycleManagementPlugin
import com.rudderstack.sdk.kotlin.android.plugins.lifecyclemanagment.ProcessLifecycleManagementPlugin
import com.rudderstack.sdk.kotlin.android.utils.UniqueIdProvider
import com.rudderstack.sdk.kotlin.android.utils.uniqueWriteKey
import com.rudderstack.sdk.kotlin.core.AnalyticsConfiguration
import com.rudderstack.sdk.kotlin.core.internals.logger.Logger
import com.rudderstack.sdk.kotlin.core.internals.logger.LoggerAnalytics
import com.rudderstack.sdk.kotlin.core.internals.utils.RunningWriteKeys
import com.rudderstack.sdk.kotlin.core.internals.models.Event
import com.rudderstack.sdk.kotlin.core.internals.models.SourceConfig
import com.rudderstack.sdk.kotlin.core.internals.models.TrackEvent
import com.rudderstack.sdk.kotlin.core.internals.models.emptyJsonObject
import com.rudderstack.sdk.kotlin.core.internals.models.reset.ResetEntries
import com.rudderstack.sdk.kotlin.core.internals.models.reset.ResetOptions
import com.rudderstack.sdk.kotlin.core.internals.plugins.Plugin
import com.rudderstack.sdk.kotlin.core.internals.storage.Storage
import com.rudderstack.sdk.kotlin.core.internals.storage.StorageKeys
import com.rudderstack.sdk.kotlin.core.internals.utils.DateTimeUtils
import com.rudderstack.sdk.kotlin.core.provideAnalyticsConfiguration
import io.mockk.MockKAnnotations
import io.mockk.Runs
import io.mockk.coVerify
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

private const val DEFAULT_SESSION_ID: Long = 1234567890L
private const val NEW_SESSION_ID: Long = 9876543210L
private const val TRACK_EVENT_NAME = "Track event 1"
private const val NEW_EVENT_NAME = "New Event Name"
private const val USER_ID = "test-user-id"
private const val DEVICE_ID = "device-1"
private val TRAITS = buildJsonObject { put("name", "Test User"); put("email", "test@example.com") }

class AnalyticsTest {

    @MockK
    private lateinit var mockApplication: Application

    @MockK
    private lateinit var mockAnalyticsConfiguration: AnalyticsConfiguration

    @MockK
    private lateinit var mockStorage: Storage

    @MockK
    private lateinit var mockLogger: Logger

    private val testDispatcher = StandardTestDispatcher()
    private val testScope = TestScope(testDispatcher)
    private lateinit var configuration: Configuration
    private lateinit var analytics: Analytics

    @OptIn(ExperimentalCoroutinesApi::class)
    @BeforeEach
    fun setup() {
        MockKAnnotations.init(this, relaxed = true)
        // Although we don't need this in the current test class, it is needed due to the know issue with the use of Dispatchers.main.
        Dispatchers.setMain(testDispatcher)

        mockkConstructor(DeviceInfoPlugin::class)
        every {
            anyConstructed<DeviceInfoPlugin>().getDeviceInfo()
        } returns emptyJsonObject

        // Mock ProcessLifecycleManagementPlugin
        mockkConstructor(ProcessLifecycleManagementPlugin::class)
        every {
            anyConstructed<ProcessLifecycleManagementPlugin>().setup(any())
        } just Runs

        // Mock ActivityLifecycleManagementPlugin
        mockkConstructor(ActivityLifecycleManagementPlugin::class)
        every {
            anyConstructed<ActivityLifecycleManagementPlugin>().setup(any())
        } just Runs

        mockkConstructor(SourceConfigRefreshPlugin::class)
        every {
            anyConstructed<SourceConfigRefreshPlugin>().setup(any())
        } just Runs

        // Mock Analytics Configuration
        mockkStatic(::provideAnalyticsConfiguration)
        every { provideAnalyticsConfiguration(any(), any()) } returns mockAnalyticsConfiguration
        mockAnalyticsConfiguration.apply {
            every { logger } returns mockLogger
            every { analyticsScope } returns testScope
            every { analyticsDispatcher } returns testDispatcher
            every { fileStorageDispatcher } returns testDispatcher
            every { keyValueStorageDispatcher } returns testDispatcher
            every { networkDispatcher } returns testDispatcher
            every { integrationsDispatcher } returns testDispatcher
            every { storage } returns mockStorage
        }

        // Mock SessionId
        mockkObject(DateTimeUtils)
        every { DateTimeUtils.getSystemCurrentTime() } returns DEFAULT_SESSION_ID.toMilliSeconds()

        // Mock LoggerAnalytics
        mockkObject(LoggerAnalytics)

        configuration = Configuration(
            application = mockApplication,
            writeKey = uniqueWriteKey(),
            dataPlaneUrl = "<data_plane_url>",
        )
        analytics = Analytics(configuration)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @AfterEach
    fun tearDown() {
        // Although we don't need this in the current test class, it is needed due to the know issue with the use of Dispatchers.main.
        Dispatchers.resetMain()
        unmockkObject(UniqueIdProvider)
    }

    private fun configuration(writeKey: String, collectDeviceId: Boolean) = Configuration(
        application = mockApplication,
        writeKey = writeKey,
        dataPlaneUrl = "<data_plane_url>",
        collectDeviceId = collectDeviceId,
    )

    private fun storeDeviceIdAsAnonymousId() {
        mockkObject(UniqueIdProvider)
        every { UniqueIdProvider.getDeviceId(any()) } returns DEVICE_ID
        every { mockStorage.readString(StorageKeys.ANONYMOUS_ID, any()) } returns DEVICE_ID
    }

    @Test
    fun `given a running instance for a write key, when a second instance is created for it, then the second does not start`() {
        val second = Analytics(configuration)

        assertNull(second.anonymousId)
        verify(exactly = 1) { mockLogger.error(match { it.contains("already runs in this process") }, any()) }
        verify(exactly = 1) { mockAnalyticsConfiguration.sourceConfigManager = any() }
        verify(exactly = 1) { anyConstructed<ProcessLifecycleManagementPlugin>().setup(any()) }
    }

    @Test
    fun `given the device ID as anonymous ID, when an instance without device ID collection starts, then only the anonymous ID changes`() {
        storeDeviceIdAsAnonymousId()
        every { mockStorage.readString(StorageKeys.USER_ID, any()) } returns USER_ID

        val started = Analytics(configuration(uniqueWriteKey(), collectDeviceId = false))
        testDispatcher.scheduler.runCurrent()

        assertNotEquals(DEVICE_ID, started.anonymousId)
        assertEquals(USER_ID, started.userId)
        coVerify { mockStorage.write(StorageKeys.ANONYMOUS_ID, started.anonymousId!!) }
    }

    @Test
    fun `given an instance that still closes its store, when the next one starts without device ID collection, then only the anonymous ID changes`() {
        val writeKey = uniqueWriteKey()
        storeDeviceIdAsAnonymousId()
        val closing = Analytics(configuration(writeKey, collectDeviceId = true))
        closing.identify(USER_ID, TRAITS)
        closing.shutdown()

        val next = Analytics(configuration(writeKey, collectDeviceId = false))

        assertNotNull(next.anonymousId)
        assertNotEquals(DEVICE_ID, next.anonymousId)
        assertEquals(USER_ID, next.userId)
        assertEquals(TRAITS, next.traits)
    }

    @Test
    fun `given a running instance with the device ID, when a second one without device ID collection is refused, then the saved ID stays`() {
        val writeKey = uniqueWriteKey()
        storeDeviceIdAsAnonymousId()
        val running = Analytics(configuration(writeKey, collectDeviceId = true))

        Analytics(configuration(writeKey, collectDeviceId = false))
        testDispatcher.scheduler.runCurrent()

        assertEquals(DEVICE_ID, running.anonymousId)
        coVerify(exactly = 0) { mockStorage.write(StorageKeys.ANONYMOUS_ID, match<String> { it != analytics.anonymousId }) }
    }

    @Test
    fun `given an instance whose setup fails, when a new instance is created for its write key, then the new instance starts`() {
        val writeKey = uniqueWriteKey()
        every { anyConstructed<ProcessLifecycleManagementPlugin>().setup(any()) } throws IllegalStateException("setup failed")
        assertThrows<IllegalStateException> { Analytics(Configuration(application = mockApplication, writeKey = writeKey, dataPlaneUrl = "<data_plane_url>")) }
        every { anyConstructed<ProcessLifecycleManagementPlugin>().setup(any()) } just Runs

        val next = Analytics(Configuration(application = mockApplication, writeKey = writeKey, dataPlaneUrl = "<data_plane_url>"))

        assertNotNull(next.anonymousId)
    }

    @Test
    fun `given an instance whose Android setup runs, when a wrapper looks up its write key, then it finds the instance only after the setup`() {
        val writeKey = uniqueWriteKey()
        var foundDuringSetup: com.rudderstack.sdk.kotlin.core.Analytics? = null
        every { anyConstructed<ProcessLifecycleManagementPlugin>().setup(any()) } answers { foundDuringSetup = RunningWriteKeys.find(writeKey) }

        val started = Analytics(Configuration(application = mockApplication, writeKey = writeKey, dataPlaneUrl = "<data_plane_url>"))

        assertNull(foundDuringSetup)
        assertSame(started, RunningWriteKeys.find(writeKey))
    }

    @Test
    fun `given sessionId is of invalid length, when manual session is invoked, then session should not change`() {
        val sessionId = 1234L
        foregroundApp()

        analytics.startSession(sessionId)

        assertEquals(DEFAULT_SESSION_ID, analytics.sessionId)
    }

    @Test
    fun `given the app is never foregrounded, when sessionId is fetched, then it is null`() {
        assertNull(analytics.sessionId)
    }

    @Test
    fun `given an automatic session and the app in the background, when sessionId is fetched, then it is null`() {
        foregroundApp()
        backgroundApp()

        assertNull(analytics.sessionId)
    }

    @Test
    fun `given the app is never foregrounded, when startSession is called, then a manual session still starts`() {
        analytics.startSession(NEW_SESSION_ID)

        assertEquals(NEW_SESSION_ID, analytics.sessionId)
    }

    @Test
    fun `given manual session is active, when session is ended, then no session info should be present in the events`() {
        val sessionId = 9876543210L
        analytics.startSession(sessionId)

        analytics.endSession()

        assertNull(analytics.sessionId)
    }

    @Test
    fun `given session is active, when sessionID is fetched, then it should match with the expected value`() {
        foregroundApp()

        val sessionId = analytics.sessionId

        assertEquals(DEFAULT_SESSION_ID, sessionId)
    }

    @Test
    fun `given sessionId is of valid length, when manual session is invoked, then a new session should be started`() {
        analytics.startSession(NEW_SESSION_ID)

        assertEquals(NEW_SESSION_ID, analytics.sessionId)
    }

    @Test
    fun `given session is active, when reset is called, then session should refresh`() {
        foregroundApp()
        every { DateTimeUtils.getSystemCurrentTime() } returns NEW_SESSION_ID.toMilliSeconds()

        analytics.reset()

        assertEquals(NEW_SESSION_ID, analytics.sessionId)
    }

    @Test
    fun `given user data and session exist, when reset is called with Android ResetOptions with all flags enabled, then all data including session should be reset`() {
        // Setup initial state with user data
        foregroundApp()
        analytics.identify(userId = USER_ID, traits = TRAITS)
        val originalAnonymousId = analytics.anonymousId
        val originalSessionId = analytics.sessionId
        
        every { DateTimeUtils.getSystemCurrentTime() } returns NEW_SESSION_ID.toMilliSeconds()
        val resetOptions = AndroidResetOptions(
            entries = AndroidResetEntries(
                anonymousId = true,
                userId = true,
                traits = true,
                session = true
            )
        )

        analytics.reset(resetOptions)

        // Verify all data was reset
        val newAnonymousId = analytics.anonymousId
        val newUserId = analytics.userId
        val newTraits = analytics.traits
        val newSessionId = analytics.sessionId
        
        assertTrue(newAnonymousId != originalAnonymousId) // AnonymousId should be regenerated
        assertEquals("", newUserId) // UserId should be empty
        assertEquals(emptyJsonObject, newTraits) // Traits should be empty
        assertEquals(NEW_SESSION_ID, newSessionId) // Session should be refreshed
        assertTrue(newSessionId != originalSessionId)
    }

    @Test
    fun `given active session, when reset is called with session flag disabled, then session should remain unchanged`() {
        // Setup initial state with user data
        analytics.identify(userId = USER_ID, traits = TRAITS)
        val originalAnonymousId = analytics.anonymousId
        val originalSessionId = analytics.sessionId
        
        val resetOptions = AndroidResetOptions(
            entries = AndroidResetEntries(
                anonymousId = true,
                userId = true,
                traits = true,
                session = false
            )
        )

        analytics.reset(resetOptions)

        // Verify core data was reset but session remained unchanged
        val newAnonymousId = analytics.anonymousId
        val newUserId = analytics.userId
        val newTraits = analytics.traits
        val newSessionId = analytics.sessionId
        
        assertTrue(newAnonymousId != originalAnonymousId) // AnonymousId should be regenerated
        assertEquals("", newUserId) // UserId should be empty
        assertEquals(emptyJsonObject, newTraits) // Traits should be empty
        assertEquals(originalSessionId, newSessionId) // Session should remain unchanged
    }

    @Test
    fun `given core ResetOptions is passed, when reset is called, then debug warning should be logged about using Android ResetOptions`() {
        val coreResetOptions = ResetOptions(
            entries = ResetEntries(
                anonymousId = true,
                userId = true,
                traits = true
            )
        )

        analytics.reset(coreResetOptions)

        verify(exactly = 1) {
            mockLogger.debug("Analytics(android): The options should be of type Android ResetOptions")
        }
    }

    @Test
    fun `given Android ResetOptions is passed, when reset is called, then no warning should be logged`() {
        val androidResetOptions = AndroidResetOptions(
            entries = AndroidResetEntries(
                anonymousId = true,
                userId = true,
                traits = true,
                session = true
            )
        )

        analytics.reset(androidResetOptions)

        verify(exactly = 0) {
            mockLogger.debug("Analytics(android): The options should be of type Android ResetOptions")
        }
    }
    
    @Test
    fun `given mixed Android flags, when reset is called, then only enabled flags should be processed`() {
        // Setup initial state with user data
        foregroundApp()
        analytics.identify(userId = USER_ID, traits = TRAITS)
        val originalAnonymousId = analytics.anonymousId
        val originalTraits = analytics.traits
        val originalSessionId = analytics.sessionId

        every { DateTimeUtils.getSystemCurrentTime() } returns NEW_SESSION_ID.toMilliSeconds()
        val resetOptions = AndroidResetOptions(
            entries = AndroidResetEntries(
                anonymousId = false,
                userId = true,
                traits = false,
                session = true
            )
        )

        analytics.reset(resetOptions)

        // Verify no data was changed when all flags are false
        val newAnonymousId = analytics.anonymousId
        val newUserId = analytics.userId
        val newTraits = analytics.traits
        val newSessionId = analytics.sessionId
        
        assertEquals(originalAnonymousId, newAnonymousId) // AnonymousId should remain unchanged
        assertEquals("", newUserId) // UserId should be cleared
        assertEquals(originalTraits, newTraits) // Traits should remain unchanged
        assertTrue(newSessionId != originalSessionId) // Session should change
    }

    @Test
    fun `given SDK is not active, when reset with Android options is called, then no reset operations should occur`() {
        analytics.shutdown()
        val resetOptions = AndroidResetOptions(
            entries = AndroidResetEntries(
                anonymousId = true,
                userId = true,
                traits = true,
                session = true
            )
        )

        analytics.reset(resetOptions)

        // After shutdown, sessionId should be null
        assertNull(analytics.sessionId)
    }

    @Test
    fun `when custom plugin is dynamically added, then it should intercept the message and process event`() =
        runTest(testDispatcher) {
            val customPlugin = provideCustomPlugin()

            analytics.add(customPlugin)
            analytics.track(TRACK_EVENT_NAME)
            testDispatcher.scheduler.runCurrent()
            disableSource()
            coVerify(exactly = 1) {
                mockStorage.write(StorageKeys.EVENT, withArg<String> { eventString ->
                    assertTrue(eventString.contains(NEW_EVENT_NAME))
                })
            }
        }

    @Test
    fun `when custom plugin is dynamically removed, then it shouldn't intercept the message and process event`() =
        runTest(testDispatcher) {
            val customPlugin = provideCustomPlugin()
            analytics.add(customPlugin)

            analytics.remove(customPlugin)
            analytics.track(TRACK_EVENT_NAME)
            testDispatcher.scheduler.runCurrent()
            disableSource()
            coVerify(exactly = 1) {
                mockStorage.write(StorageKeys.EVENT, withArg<String> { eventString ->
                    assertTrue(eventString.contains(TRACK_EVENT_NAME))
                })
            }
        }

    @Test
    fun `when SDK is initialised, then AndroidLogger should be set`() {
        verify(exactly = 1) {
            LoggerAnalytics.setPlatformLogger(any<AndroidLogger>())
        }
    }

    @Test
    fun `given session is active, when shutdown is called, then sessionId should be null`() = runTest(testDispatcher) {
        analytics.shutdown()
        testDispatcher.scheduler.runCurrent()

        assertNull(analytics.sessionId)
    }

    // An automatic session now starts on the first foreground, so simulate one.
    private fun foregroundApp() {
        analytics.processLifecycleManagementPlugin.onStart(mockk(relaxed = true))
    }

    private fun backgroundApp() {
        analytics.processLifecycleManagementPlugin.onStop(mockk(relaxed = true))
    }

    private fun disableSource() {
        analytics.sourceConfigState.dispatch(
            SourceConfig.UpdateAction(
                SourceConfig(
                    source = SourceConfig.initialState().source.copy(isSourceEnabled = false)
                )
            )
        )
    }
}

private fun provideCustomPlugin() = object : Plugin {
    override val pluginType: Plugin.PluginType = Plugin.PluginType.OnProcess
    override lateinit var analytics: com.rudderstack.sdk.kotlin.core.Analytics

    override suspend fun intercept(event: Event): Event? {
        if (event is TrackEvent) {
            event.event = NEW_EVENT_NAME
        }
        return super.intercept(event)
    }
}

private fun Long.toMilliSeconds() = this * 1000L
