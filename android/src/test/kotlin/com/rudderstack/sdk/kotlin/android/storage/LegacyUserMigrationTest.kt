package com.rudderstack.sdk.kotlin.android.storage

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.provider.Settings
import android.util.Base64
import com.rudderstack.sdk.kotlin.core.internals.storage.StorageKeys
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.io.File

private const val WRITE_KEY = "key-1"
private const val DEVICE_ID = "device-1"
private const val LEGACY_USER_TRAITS = """{"anonymousId":"anon-1","id":"user-1","userId":"user-1","plan":"pro"}"""

class LegacyUserMigrationTest {

    @TempDir
    lateinit var filesDir: File

    private val application = mockk<Application>(relaxed = true)
    private val legacy = mutableMapOf<String, Any>()
    private val store = mutableMapOf<String, Any>()

    @BeforeEach
    fun setUp() {
        mockkStatic(Base64::class, Settings.Secure::class)
        every { Base64.encodeToString(any(), Base64.NO_WRAP) } answers {
            java.util.Base64.getEncoder().encodeToString(firstArg<ByteArray>())
        }
        every { Settings.Secure.getString(any(), Settings.Secure.ANDROID_ID) } returns DEVICE_ID
        every { application.filesDir } returns filesDir
        every { application.getSharedPreferences("rl_prefs", Context.MODE_PRIVATE) } returns preferences(legacy)
        every { application.getSharedPreferences("rl_prefs-$WRITE_KEY", Context.MODE_PRIVATE) } returns preferences(store)
    }

    @AfterEach
    fun tearDown() {
        unmockkStatic(Base64::class, Settings.Secure::class)
    }

    @Test
    fun `given a legacy user, when the migration runs, then the user and the app version move and the legacy data stays`() {
        saveLegacyUser()
        saveLegacyWriteKey(WRITE_KEY)
        val legacyBefore = legacy.toMap()

        migrate()

        val expected = mapOf(
            StorageKeys.ANONYMOUS_ID.key to "anon-1",
            StorageKeys.USER_ID.key to "user-1",
            StorageKeys.TRAITS.key to """{"plan":"pro"}""",
            StorageKeys.APP_VERSION.key to "1.0",
            StorageKeys.APP_BUILD.key to 7L,
        )
        assertEquals(expected, store)
        assertEquals(legacyBefore, legacy)
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = [
            """{"id":"user-1","userId":"user-1"} | user-1 | {}""",
            """{"id":"crm-1","userId":"user-1"}  | user-1 | {"id":"crm-1"}""",
            """{"id":"user-1"}                   | user-1 | {}""",
            """{"plan":"pro"}                    |        | {"plan":"pro"}""",
            """not json                          |        | {}""",
        ]
    )
    fun `given legacy traits, when the migration runs, then only a copy of the user ID leaves the traits`(
        legacyTraits: String,
        expectedUserId: String?,
        expectedTraits: String,
    ) {
        saveLegacyUser(traits = legacyTraits)

        migrate()

        assertEquals(expectedUserId, store[StorageKeys.USER_ID.key])
        assertEquals(expectedTraits, store[StorageKeys.TRAITS.key])
    }

    @Test
    fun `given data of a version before 1_6, when the migration runs, then the ID in the traits and the old build key are used`() {
        legacy["rl_traits"] = LEGACY_USER_TRAITS
        legacy["rl_application_info_key"] = 7

        migrate()

        assertEquals("anon-1", store[StorageKeys.ANONYMOUS_ID.key])
        assertEquals(7L, store[StorageKeys.APP_BUILD.key])
    }

    @Test
    fun `given the device ID as anonymous ID, when device ID collection is off, then only the anonymous ID stays behind`() {
        saveLegacyUser(anonymousId = DEVICE_ID)

        migrate(collectDeviceId = false)

        assertEquals(null, store[StorageKeys.ANONYMOUS_ID.key])
        assertEquals("user-1", store[StorageKeys.USER_ID.key])
    }

    @Test
    fun `given another write key, an opt-out or no legacy data, when the migration runs, then nothing moves`() {
        migrate()
        assertEquals(emptyMap<String, Any>(), store)

        saveLegacyUser()
        saveLegacyWriteKey("key-2")
        migrate()
        assertEquals(emptyMap<String, Any>(), store)

        saveLegacyWriteKey(WRITE_KEY)
        legacy["rl_opt_status"] = true
        migrate()
        assertEquals(emptyMap<String, Any>(), store)
    }

    @Test
    fun `given a store with data, when the migration runs, then the store does not change`() {
        saveLegacyUser()
        store[StorageKeys.ANONYMOUS_ID.key] = "anon-new"

        migrate()

        assertEquals(mapOf<String, Any>(StorageKeys.ANONYMOUS_ID.key to "anon-new"), store)
    }

    private fun migrate(collectDeviceId: Boolean = true) =
        migrateLegacyUser(application, WRITE_KEY, collectDeviceId, mockk(relaxed = true))

    private fun saveLegacyUser(anonymousId: String = "anon-1", traits: String = LEGACY_USER_TRAITS) {
        legacy["rl_anonymous_id_key"] = anonymousId
        legacy["rl_traits"] = traits
        legacy["rl_application_version_key"] = "1.0"
        legacy["rl_application_build_key"] = 7
    }

    private fun saveLegacyWriteKey(writeKey: String) {
        val authHeader = java.util.Base64.getEncoder().encodeToString("$writeKey:".toByteArray())
        File(filesDir, "RudderFlushConfig").writeText("serialized object, $authHeader, more fields")
    }

    private fun preferences(values: MutableMap<String, Any>): SharedPreferences {
        val editor = mockk<SharedPreferences.Editor>(relaxed = true)
        every { editor.putString(any(), any()) } answers { editor.also { values[firstArg()] = secondArg<String>() } }
        every { editor.putLong(any(), any()) } answers { editor.also { values[firstArg()] = secondArg<Long>() } }
        return mockk {
            every { all } answers { values.toMap() }
            every { edit() } returns editor
        }
    }
}
