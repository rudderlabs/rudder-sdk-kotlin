package com.rudderstack.sdk.kotlin.android.storage

import android.content.Context
import com.rudderstack.sdk.kotlin.BuildConfig
import com.rudderstack.sdk.kotlin.android.storage.exceptions.QueuedPayloadTooLargeException
import com.rudderstack.sdk.kotlin.core.internals.logger.Logger
import com.rudderstack.sdk.kotlin.core.internals.platform.PlatformType
import com.rudderstack.sdk.kotlin.core.internals.storage.EventBatchFileManager
import com.rudderstack.sdk.kotlin.core.internals.storage.KeyValueStorage
import com.rudderstack.sdk.kotlin.core.internals.storage.LibraryVersion
import com.rudderstack.sdk.kotlin.core.internals.storage.MAX_PAYLOAD_SIZE
import com.rudderstack.sdk.kotlin.core.internals.storage.Storage
import com.rudderstack.sdk.kotlin.core.internals.storage.StorageKeys
import com.rudderstack.sdk.kotlin.core.internals.utils.UseWithCaution
import com.rudderstack.sdk.kotlin.core.internals.utils.appendWriteKey
import com.rudderstack.sdk.kotlin.core.internals.utils.toAndroidPrefsKey
import java.io.File

internal const val RUDDER_PREFS = "rl_prefs"
private const val DIRECTORY_NAME = "rudder-android-store"

@Suppress("Detekt.TooManyFunctions")
internal class AndroidStorage(
    private val context: Context,
    private val writeKey: String,
    platformType: PlatformType,
    private val logger: Logger,
    private val rudderPrefsRepo: KeyValueStorage = SharedPrefsStore(
        context = context,
        prefsName = RUDDER_PREFS.toAndroidPrefsKey(writeKey),
        logger = logger
    ),
    private val storageDirectory: File = context.getDir(DIRECTORY_NAME.appendWriteKey(writeKey), Context.MODE_PRIVATE),
    private val eventBatchFile: EventBatchFileManager = EventBatchFileManager(
        directory = storageDirectory,
        writeKey = writeKey,
        keyValueStorage = rudderPrefsRepo,
        platformType = platformType,
        logger = logger,
    ),
) : Storage {

    override suspend fun write(key: StorageKeys, value: Boolean) {
        if (key != StorageKeys.EVENT) {
            rudderPrefsRepo.save(key.key, value)
        }
    }

    override suspend fun write(key: StorageKeys, value: String) {
        if (key == StorageKeys.EVENT) {
            if (value.length < MAX_PAYLOAD_SIZE) {
                eventBatchFile.storeEvent(value)
            } else {
                throw QueuedPayloadTooLargeException("queued payload is too large")
            }
        } else {
            rudderPrefsRepo.save(key.key, value)
        }
    }

    override suspend fun write(key: StorageKeys, value: Int) {
        if (key != StorageKeys.EVENT) {
            rudderPrefsRepo.save(key.key, value)
        }
    }

    override suspend fun write(key: StorageKeys, value: Long) {
        if (key != StorageKeys.EVENT) {
            rudderPrefsRepo.save(key.key, value)
        }
    }

    override suspend fun remove(key: StorageKeys) {
        rudderPrefsRepo.clear(key.key)
    }

    override fun remove(filePath: String) {
        eventBatchFile.remove(filePath)
    }

    override suspend fun rollover() {
        eventBatchFile.rollover()
    }

    override fun close() {
        eventBatchFile.closeAndReset()
        logger.debug("AndroidStorage: Storage closed")
    }

    override fun readInt(key: StorageKeys, defaultVal: Int): Int {
        return rudderPrefsRepo.getInt(key.key, defaultVal)
    }

    override fun readBoolean(key: StorageKeys, defaultVal: Boolean): Boolean {
        return rudderPrefsRepo.getBoolean(key.key, defaultVal)
    }

    override fun readLong(key: StorageKeys, defaultVal: Long): Long {
        return rudderPrefsRepo.getLong(key.key, defaultVal)
    }

    override fun readString(key: StorageKeys, defaultVal: String): String {
        return if (key == StorageKeys.EVENT) {
            eventBatchFile.read().joinToString()
        } else {
            rudderPrefsRepo.getString(key.key, defaultVal)
        }
    }

    override fun readFileList(): List<String> {
        return eventBatchFile.read()
    }

    override fun readBatchContent(batchRef: String): String? {
        return eventBatchFile.readContent(batchRef)
    }

    override fun getBatchId(batchRef: String): Int = File(batchRef).name.toIntOrNull() ?: 0

    override fun getLibraryVersion(): LibraryVersion {
        return object : LibraryVersion {
            override fun getLibraryName(): String = BuildConfig.LIBRARY_NAME

            override fun getVersionName(): String = BuildConfig.VERSION_NAME

            override fun getBuildVersion(): String = android.os.Build.VERSION.SDK_INT.toString()
        }
    }

    @UseWithCaution
    override fun delete() {
        rudderPrefsRepo.delete()
        storageDirectory.deleteRecursively().let { isDeleted ->
            logger.debug("AndroidStorage: Storage directory deleted: $isDeleted")
        }
    }
}

/**
 * Provides an instance of [AndroidStorage] for use in the SDK.
 *
 * @param writeKey The write key used to identify the storage location.
 * @param application The application context.
 * @param platformType The platform type used for event file ordering behaviour.
 * @return An instance of [AndroidStorage].
 */
internal fun provideAndroidStorage(
    writeKey: String,
    application: Context,
    platformType: PlatformType,
    logger: Logger
): Storage {
    return AndroidStorage(
        context = application,
        writeKey = writeKey,
        platformType = platformType,
        logger = logger,
    )
}
