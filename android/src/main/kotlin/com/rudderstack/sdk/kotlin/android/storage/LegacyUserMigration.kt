package com.rudderstack.sdk.kotlin.android.storage

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import androidx.core.content.edit
import com.rudderstack.sdk.kotlin.android.utils.UniqueIdProvider
import com.rudderstack.sdk.kotlin.core.internals.logger.Logger
import com.rudderstack.sdk.kotlin.core.internals.models.emptyJsonObject
import com.rudderstack.sdk.kotlin.core.internals.storage.StorageKeys
import com.rudderstack.sdk.kotlin.core.internals.utils.LenientJson
import com.rudderstack.sdk.kotlin.core.internals.utils.toAndroidPrefsKey
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.File

private const val LEGACY_PREFS = "rl_prefs"
private const val LEGACY_FLUSH_CONFIG_FILE = "RudderFlushConfig"
private const val LEGACY_ANONYMOUS_ID = "rl_anonymous_id_key"
private const val LEGACY_TRAITS = "rl_traits"
private const val LEGACY_OPT_OUT = "rl_opt_status"
private const val LEGACY_APP_VERSION = "rl_application_version_key"
private const val LEGACY_APP_BUILD = "rl_application_build_key"
private const val LEGACY_APP_BUILD_BEFORE_1_5_2 = "rl_application_info_key"
private const val LEGACY_USER_CLAIMED_BY = "rudder_user_claimed_by"
private const val ANONYMOUS_ID_TRAIT = "anonymousId"
private const val USER_ID_TRAIT = "userId"
private const val ID_TRAIT = "id"

/** Copies the user of the legacy `rudder-sdk-android` into the empty store of [writeKey], once for each app. Call it before the SDK reads that store. */
@Synchronized
@Suppress("TooGenericExceptionCaught")
internal fun migrateLegacyUser(application: Application, writeKey: String, collectDeviceId: Boolean, logger: Logger) {
    try {
        val store = application.getSharedPreferences(RUDDER_PREFS.toAndroidPrefsKey(writeKey), Context.MODE_PRIVATE)
        val legacyStore = application.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)
        if (canClaimLegacyUser(legacyStore.all, writeKey, application)) {
            if (store.all.isEmpty()) store.copyLegacyUser(legacyStore.all, logger)
            // Written last and outside the new store, so a lost write runs this again, and a store cleanup does not.
            legacyStore.edit { putString(LEGACY_USER_CLAIMED_BY, writeKey) }
        }
        if (!collectDeviceId) store.removeDeviceIdAsAnonymousId(application)
    } catch (e: Exception) {
        logger.error("LegacyUserMigration: The user of the legacy SDK did not move.", e)
    }
}

private fun canClaimLegacyUser(legacy: Map<String, *>, writeKey: String, context: Context): Boolean =
    LEGACY_USER_CLAIMED_BY !in legacy && legacyAnonymousId(legacy) != null && legacySdkUsed(writeKey, context)

private fun SharedPreferences.copyLegacyUser(legacy: Map<String, *>, logger: Logger) {
    if (legacy[LEGACY_OPT_OUT] == true) {
        logger.info("LegacyUserMigration: The user opted out in the legacy SDK, so the SDK starts with a new user.")
        return
    }
    edit {
        putString(StorageKeys.ANONYMOUS_ID.key, legacyAnonymousId(legacy))
        putIdentity(parseTraits(legacy[LEGACY_TRAITS] as? String))
        putAppVersion(legacy)
    }
    logger.info("LegacyUserMigration: The user of the legacy SDK moved to this SDK.")
}

// Legacy versions before 1.18 used the device ID as the anonymous ID. The SDK then creates a new anonymous ID.
private fun SharedPreferences.removeDeviceIdAsAnonymousId(application: Application) {
    val anonymousId = getString(StorageKeys.ANONYMOUS_ID.key, null) ?: return
    if (anonymousId == UniqueIdProvider.getDeviceId(application)) edit { remove(StorageKeys.ANONYMOUS_ID.key) }
}

private fun legacyAnonymousId(legacy: Map<String, *>): String? = (legacy[LEGACY_ANONYMOUS_ID] as? String)?.ifEmpty { null }
    ?: parseTraits(legacy[LEGACY_TRAITS] as? String).text(ANONYMOUS_ID_TRAIT)

private fun SharedPreferences.Editor.putIdentity(traits: JsonObject) {
    val userId = traits.text(USER_ID_TRAIT) ?: traits.text(ID_TRAIT)
    userId?.let { putString(StorageKeys.USER_ID.key, it) }
    // The legacy SDK stores the user ID as `id` too. Any other `id` is a trait of the app.
    val isIdCopy = userId != null && traits.text(ID_TRAIT) == userId
    val customerTraits = traits - setOfNotNull(ANONYMOUS_ID_TRAIT, USER_ID_TRAIT, ID_TRAIT.takeIf { isIdCopy })
    putString(StorageKeys.TRAITS.key, JsonObject(customerTraits).toString())
}

private fun SharedPreferences.Editor.putAppVersion(legacy: Map<String, *>) {
    (legacy[LEGACY_APP_VERSION] as? String)?.let { putString(StorageKeys.APP_VERSION.key, it) }
    ((legacy[LEGACY_APP_BUILD] ?: legacy[LEGACY_APP_BUILD_BEFORE_1_5_2]) as? Int)
        ?.let { putLong(StorageKeys.APP_BUILD.key, it.toLong()) }
}

private fun parseTraits(json: String?): JsonObject =
    json?.let { runCatching { LenientJson.parseToJsonElement(it) as? JsonObject }.getOrNull() } ?: emptyJsonObject

private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.ifEmpty { null }

// The legacy SDK stores its write key only inside the auth header of this file, after its first source config.
private fun legacySdkUsed(writeKey: String, context: Context): Boolean {
    val file = File(context.filesDir, LEGACY_FLUSH_CONFIG_FILE)
    if (!file.isFile) return true
    val content = file.readText(Charsets.ISO_8859_1)
    // Old versions of the legacy SDK encoded the header with a line break at the end.
    return listOf(Base64.NO_WRAP, Base64.DEFAULT).any { flags ->
        val authHeader = Base64.encodeToString("$writeKey:".toByteArray(), flags)
        // Java serialization writes the length first, so this does not match the end of a longer header.
        content.contains("\u0000${authHeader.length.toChar()}$authHeader")
    }
}
