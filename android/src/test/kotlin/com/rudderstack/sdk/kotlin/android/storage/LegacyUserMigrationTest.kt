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
import org.junit.jupiter.params.provider.ValueSource
import java.io.File
import java.io.ObjectOutputStream
import java.io.Serializable

private const val WRITE_KEY = "key-1"
private const val OTHER_WRITE_KEY = "key-9"
private const val DEVICE_ID = "device-1"
private const val LEGACY_USER_TRAITS = """{"anonymousId":"anon-1","id":"user-1","userId":"user-1","plan":"pro"}"""

private class LegacyFlushConfig(val authHeaderString: String, val dataPlaneUrl: String) : Serializable

class LegacyUserMigrationTest {

    @TempDir
    lateinit var filesDir: File

    private val application = mockk<Application>(relaxed = true)
    private val legacy = mutableMapOf<String, Any>()
    private val store = mutableMapOf<String, Any>()
    private val otherStore = mutableMapOf<String, Any>()

    @BeforeEach
    fun setUp() {
        mockkStatic(Base64::class, Settings.Secure::class)
        every { Base64.encodeToString(any(), any()) } answers {
            encodeHeader(firstArg(), lineBreak = secondArg<Int>() == Base64.DEFAULT)
        }
        every { Settings.Secure.getString(any(), Settings.Secure.ANDROID_ID) } returns DEVICE_ID
        every { application.filesDir } returns filesDir
        every { application.getSharedPreferences("rl_prefs", Context.MODE_PRIVATE) } returns preferences(legacy)
        every { application.getSharedPreferences("rl_prefs-$WRITE_KEY", Context.MODE_PRIVATE) } returns preferences(store)
        every { application.getSharedPreferences("rl_prefs-$OTHER_WRITE_KEY", Context.MODE_PRIVATE) } returns preferences(otherStore)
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
        assertEquals(legacyBefore, legacy - "rudder_user_claimed_by")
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
    fun `given data of a version before 1_5_2, when the migration runs, then the ID in the traits and the old build key are used`() {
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
    fun `given a migrated device ID, when a later launch turns device ID collection off, then only the anonymous ID goes`() {
        saveLegacyUser(anonymousId = DEVICE_ID)
        migrate()
        assertEquals(DEVICE_ID, store[StorageKeys.ANONYMOUS_ID.key])

        migrate(collectDeviceId = false)

        assertEquals(null, store[StorageKeys.ANONYMOUS_ID.key])
        assertEquals("user-1", store[StorageKeys.USER_ID.key])
        assertEquals("""{"plan":"pro"}""", store[StorageKeys.TRAITS.key])
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `given a moved user, when the store is deleted later, then the user does not come back for any write key`(hasLegacyWriteKey: Boolean) {
        saveLegacyUser()
        if (hasLegacyWriteKey) saveLegacyWriteKey(WRITE_KEY)
        migrate()

        store.clear()
        migrate()
        migrate(writeKey = OTHER_WRITE_KEY)

        assertEquals(emptyMap<String, Any>(), store)
        assertEquals(emptyMap<String, Any>(), otherStore)
    }

    @Test
    fun `given a store that already has a user, when it is deleted later, then the legacy user does not move`() {
        saveLegacyUser()
        store[StorageKeys.ANONYMOUS_ID.key] = "anon-new"
        migrate()

        store.clear()
        migrate()

        assertEquals(emptyMap<String, Any>(), store)
    }

    @Test
    fun `given another write key that starts first, when the legacy write key starts, then it still gets the user`() {
        saveLegacyUser()
        saveLegacyWriteKey(WRITE_KEY)

        migrate(writeKey = OTHER_WRITE_KEY)
        migrate()

        assertEquals(emptyMap<String, Any>(), otherStore)
        assertEquals("user-1", store[StorageKeys.USER_ID.key])
    }

    @Test
    fun `given an unknown device ID, when device ID collection is off, then the whole user moves`() {
        every { Settings.Secure.getString(any(), Settings.Secure.ANDROID_ID) } returns null
        saveLegacyUser()

        migrate(collectDeviceId = false)

        assertEquals("anon-1", store[StorageKeys.ANONYMOUS_ID.key])
    }

    @Test
    fun `given an empty anonymous ID, when the migration runs, then the ID in the traits moves`() {
        saveLegacyUser(anonymousId = "")

        migrate()

        assertEquals("anon-1", store[StorageKeys.ANONYMOUS_ID.key])
    }

    @ParameterizedTest
    @CsvSource("key-1, false, true", "key-1, true, true", "key-2, false, false", "abckey-1, false, false")
    fun `given a stored write key, when the migration runs, then the user moves only to the same write key`(
        legacyWriteKey: String,
        headerHasLineBreak: Boolean,
        moves: Boolean,
    ) {
        saveLegacyUser()
        saveLegacyWriteKey(legacyWriteKey, headerHasLineBreak)

        migrate()

        assertEquals(moves, store.isNotEmpty())
    }

    @Test
    fun `given an opt-out or no legacy data, when the migration runs, then nothing moves`() {
        migrate()
        assertEquals(emptyMap<String, Any>(), store)

        saveLegacyUser()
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

    private fun migrate(writeKey: String = WRITE_KEY, collectDeviceId: Boolean = true) =
        migrateLegacyUser(application, writeKey, collectDeviceId, mockk(relaxed = true))

    private fun saveLegacyUser(anonymousId: String = "anon-1", traits: String = LEGACY_USER_TRAITS) {
        legacy["rl_anonymous_id_key"] = anonymousId
        legacy["rl_traits"] = traits
        legacy["rl_application_version_key"] = "1.0"
        legacy["rl_application_build_key"] = 7
    }

    private fun saveLegacyWriteKey(writeKey: String, headerHasLineBreak: Boolean = false) {
        val authHeader = encodeHeader("$writeKey:".toByteArray(), headerHasLineBreak)
        ObjectOutputStream(File(filesDir, "RudderFlushConfig").outputStream()).use {
            it.writeObject(LegacyFlushConfig(authHeader, "https://example.com"))
        }
    }

    private fun encodeHeader(bytes: ByteArray, lineBreak: Boolean): String =
        java.util.Base64.getEncoder().encodeToString(bytes) + if (lineBreak) "\n" else ""

    private fun preferences(values: MutableMap<String, Any>): SharedPreferences {
        val editor = mockk<SharedPreferences.Editor>(relaxed = true)
        every { editor.putString(any(), any()) } answers { editor.also { values[firstArg()] = secondArg<String>() } }
        every { editor.putLong(any(), any()) } answers { editor.also { values[firstArg()] = secondArg<Long>() } }
        every { editor.remove(any()) } answers { editor.also { values.remove(firstArg<String>()) } }
        return mockk {
            every { all } answers { values.toMap() }
            every { getString(any(), any()) } answers { values[firstArg()] as? String ?: secondArg() }
            every { edit() } returns editor
        }
    }
}
