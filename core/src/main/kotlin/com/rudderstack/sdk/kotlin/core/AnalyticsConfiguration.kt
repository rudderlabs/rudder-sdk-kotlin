package com.rudderstack.sdk.kotlin.core

import com.rudderstack.sdk.kotlin.core.internals.logger.Logger
import com.rudderstack.sdk.kotlin.core.internals.logger.provideAnalyticsLogger
import com.rudderstack.sdk.kotlin.core.internals.models.connectivity.ConnectivityState
import com.rudderstack.sdk.kotlin.core.internals.statemanagement.State
import com.rudderstack.sdk.kotlin.core.internals.storage.Storage
import com.rudderstack.sdk.kotlin.core.internals.utils.InternalRudderApi
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob

/**
 * Internal configuration for the analytics module.
 */
@InternalRudderApi
interface AnalyticsConfiguration {

    /**
     * The logger instance for this analytics configuration.
     */
    @InternalRudderApi
    val logger: Logger

    /**
     * Storage implementation for the analytics module.
     */
    val storage: Storage

    /**
     * Scope for analytics coroutines.
     */
    val analyticsScope: CoroutineScope

    /**
     * Dispatcher for analytics coroutines.
     */
    val analyticsDispatcher: CoroutineDispatcher

    /**
     * Dispatcher for file storage related tasks. It is used when events are stored/removed from files or when rollover is performed.
     */
    val fileStorageDispatcher: CoroutineDispatcher

    /**
     * Dispatcher for key-value storage related tasks.
     */
    val keyValueStorageDispatcher: CoroutineDispatcher

    /**
     * Dispatcher for network related tasks.
     */
    val networkDispatcher: CoroutineDispatcher

    /**
     * Dispatcher for integrations related tasks.
     */
    val integrationsDispatcher: CoroutineDispatcher

    /**
     * Job for analytics coroutines.
     */
    val analyticsJob: Job

    /**
     * State for connectivity.
     */
    val connectivityState: State<Boolean>

    /**
     * Source config manager.
     */
    var sourceConfigManager: SourceConfigManager

    /**
     * Indicates whether the configured write key is invalid.
     *
     * This property helps determine the validity of the write key used by the analytics module.
     * When set to true, it means an invalid write key has been detected, which may halt or restrict analytics operations.
     * Defaults to false.
     */
    var isInvalidWriteKey: Boolean
}

@OptIn(ExperimentalCoroutinesApi::class)
private class AnalyticsConfigurationImpl(
    storageProvider: () -> Storage,
    override val logger: Logger,
) : AnalyticsConfiguration {

    // Lazy, so an instance that waits for its write key creates its store only after the previous instance closes it.
    override val storage: Storage by lazy(storageProvider)

    private val handler = CoroutineExceptionHandler { _, exception ->
        logger.error("AnalyticsConfiguration: Unhandled exception in analytics coroutine scope", exception)
    }
    override val analyticsJob: Job = SupervisorJob()
    override val analyticsScope: CoroutineScope = run {
        CoroutineScope(analyticsJob + handler)
    }
    override val analyticsDispatcher: CoroutineDispatcher = Dispatchers.IO
    override val fileStorageDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)
    override val keyValueStorageDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)
    override val networkDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)
    override val integrationsDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)

    override val connectivityState: State<Boolean> = State(initialState = ConnectivityState.INITIAL_STATE)

    override lateinit var sourceConfigManager: SourceConfigManager

    override var isInvalidWriteKey: Boolean = false
}

/**
 * Get the analytics configuration.
 *
 * @param configuration The configuration object defining settings such as write key, data plane URL, logger, etc.
 * @param storageProvider Lambda to provide a custom storage implementation.
 */
@InternalRudderApi
fun provideAnalyticsConfiguration(
    configuration: Configuration,
    storageProvider: (writeKey: String, logger: Logger) -> Storage,
): AnalyticsConfiguration {
    val analyticsLogger = provideAnalyticsLogger(logger = configuration.logger, logLevel = configuration.logLevel)
    return AnalyticsConfigurationImpl({ storageProvider(configuration.writeKey, analyticsLogger) }, analyticsLogger)
}
