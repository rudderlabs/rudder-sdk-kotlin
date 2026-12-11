@file:Suppress("DEPRECATION")

package com.rudderstack.sdk.kotlin.core

import com.rudderstack.sdk.kotlin.core.internals.logger.KotlinLogger
import com.rudderstack.sdk.kotlin.core.internals.logger.LoggerAnalytics
import com.rudderstack.sdk.kotlin.core.internals.models.AliasEvent
import com.rudderstack.sdk.kotlin.core.internals.models.Event
import com.rudderstack.sdk.kotlin.core.internals.models.GroupEvent
import com.rudderstack.sdk.kotlin.core.internals.models.IdentifyEvent
import com.rudderstack.sdk.kotlin.core.internals.models.Properties
import com.rudderstack.sdk.kotlin.core.internals.models.ReservedContextValue
import com.rudderstack.sdk.kotlin.core.internals.models.RudderOption
import com.rudderstack.sdk.kotlin.core.internals.models.SDKManagedContextKey
import com.rudderstack.sdk.kotlin.core.internals.models.ScreenEvent
import com.rudderstack.sdk.kotlin.core.internals.models.SourceConfig
import com.rudderstack.sdk.kotlin.core.internals.models.TrackEvent
import com.rudderstack.sdk.kotlin.core.internals.models.Traits
import com.rudderstack.sdk.kotlin.core.internals.models.connectivity.ConnectivityState
import com.rudderstack.sdk.kotlin.core.internals.models.emptyJsonObject
import com.rudderstack.sdk.kotlin.core.internals.models.reset.ResetOptions
import com.rudderstack.sdk.kotlin.core.internals.models.useridentity.ResetUserIdentityAction
import com.rudderstack.sdk.kotlin.core.internals.models.useridentity.SetUserIdAndTraitsAction
import com.rudderstack.sdk.kotlin.core.internals.models.useridentity.SetUserIdForAliasEvent
import com.rudderstack.sdk.kotlin.core.internals.models.useridentity.UserIdentity
import com.rudderstack.sdk.kotlin.core.internals.models.useridentity.resetUserIdentity
import com.rudderstack.sdk.kotlin.core.internals.models.useridentity.storeUserId
import com.rudderstack.sdk.kotlin.core.internals.models.useridentity.storeUserIdAndTraits
import com.rudderstack.sdk.kotlin.core.internals.platform.Platform
import com.rudderstack.sdk.kotlin.core.internals.platform.PlatformType
import com.rudderstack.sdk.kotlin.core.internals.plugins.Plugin
import com.rudderstack.sdk.kotlin.core.internals.plugins.PluginChain
import com.rudderstack.sdk.kotlin.core.internals.statemanagement.State
import com.rudderstack.sdk.kotlin.core.internals.storage.StorageKeys
import com.rudderstack.sdk.kotlin.core.internals.storage.inmemory.provideInMemoryStorage
import com.rudderstack.sdk.kotlin.core.internals.storage.provideBasicStorage
import com.rudderstack.sdk.kotlin.core.internals.utils.DateTimeUtils
import com.rudderstack.sdk.kotlin.core.internals.utils.InternalRudderApi
import com.rudderstack.sdk.kotlin.core.internals.utils.RunningWriteKeys
import com.rudderstack.sdk.kotlin.core.internals.utils.UseWithCaution
import com.rudderstack.sdk.kotlin.core.internals.utils.addNameAndCategoryToProperties
import com.rudderstack.sdk.kotlin.core.internals.utils.empty
import com.rudderstack.sdk.kotlin.core.internals.utils.isAnalyticsActive
import com.rudderstack.sdk.kotlin.core.internals.utils.isSourceEnabledWithLogging
import com.rudderstack.sdk.kotlin.core.internals.utils.resolvePreferredPreviousId
import com.rudderstack.sdk.kotlin.core.internals.utils.safelyExecute
import com.rudderstack.sdk.kotlin.core.plugins.ContextSnapshotPlugin
import com.rudderstack.sdk.kotlin.core.plugins.LibraryInfoPlugin
import com.rudderstack.sdk.kotlin.core.plugins.RudderStackDataplanePlugin
import com.rudderstack.sdk.kotlin.core.plugins.SchemaGuardPlugin
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import org.jetbrains.annotations.VisibleForTesting
import java.util.concurrent.ConcurrentHashMap

/**
 * The `Analytics` class is the core of the RudderStack SDK, responsible for tracking events,
 * managing plugins, and handling the analytics lifecycle. It is designed to be highly customizable
 * with configurable coroutine scopes and dispatchers, and it supports a variety of plugins for
 * extensibility.
 *
 * This class handles the entire event processing flow from event creation to processing and sending.
 * It initializes with a `Configuration` object and optionally allows for custom coroutine
 * configurations via the `CoroutineConfiguration` interface.
 *
 * @constructor Primary constructor for creating an `Analytics` instance with a custom coroutine configuration.
 * @param configuration The configuration object that defines settings such as write key, data plane URL, logger, etc.
 * @param analyticsConfiguration The analytics configuration object that defines coroutine settings and some other variables.
 *
 * When an earlier instance for the same write key still closes its store, this instance queues every call and starts after the close.
 */
@Suppress("TooManyFunctions")
open class Analytics protected constructor(
    val configuration: Configuration,
    analyticsConfiguration: AnalyticsConfiguration,
) : AnalyticsConfiguration by analyticsConfiguration, Platform {

    // Lazy, so an instance that waits for its write key reads the store only after the previous instance closes it.
    internal val userIdentityState: State<UserIdentity> by lazy { State(initialState = UserIdentity.initialState(storage)) }

    private val pluginChain: PluginChain = PluginChain().also { it.analytics = this }

    /**
     * The `sourceConfigState` is a [State] that manages the source configuration for the analytics instance.
     */
    @InternalRudderApi
    val sourceConfigState = State(initialState = SourceConfig.initialState())

    /**
     * Records SDK-stamped base context values for the terminal context guard.
     * Registered by platform modules after all SDK context stampers.
     */
    @InternalRudderApi
    val contextSnapshotPlugin = ContextSnapshotPlugin()

    /**
     * Suppliers for the context keys the SDK re-asserts at the terminal boundary.
     *
     * Populated by whichever module owns the feature behind a key. Empty means nothing is
     * reserved, which is the correct behaviour while a platform module is still constructing.
     */
    @InternalRudderApi
    val reservedContextValues: MutableMap<SDKManagedContextKey, ReservedContextValue> = ConcurrentHashMap()

    /** Reports whether the app is in the foreground; `null` on platforms without one. */
    @InternalRudderApi
    @Volatile
    var foregroundStateProvider: (() -> Boolean)? = null

    private val processEventChannel: Channel<Event> = Channel(Channel.UNLIMITED)
    private var processEventJob: Job? = null

    @Volatile
    internal var isAnalyticsShutdown = false
        private set

    // True from the shutdown() call on, also while that call waits in the queue for the start.
    @Volatile
    internal var isShutdownRequested = false
        private set

    private val waitingCallsLock = Any()

    // The calls made while the instance waits for its write key; null once the instance starts.
    @Volatile
    private var waitingCalls: ArrayDeque<WaitingCall>? = null

    @Volatile
    private var startingThread: Thread? = null

    // True once the start loaded the user identity from the store; the getters return null before.
    @Volatile
    private var isIdentityLoaded = false

    // The time of the replayed call, so its event keeps the time at which the app made the call.
    private var replayedCallTime: String? = null

    init {
        logger.info("Analytics(core): Initialized with configuration: $configuration")
        when (RunningWriteKeys.claim(this)) {
            RunningWriteKeys.Claim.REFUSED -> {
                isAnalyticsShutdown = true
                logger.error(
                    "Analytics(core): An instance for this write key already runs in this process. This instance does " +
                        "not start and ignores every call. Reuse the running instance, or call shutdown() on it first."
                )
            }
            // A failed start shuts the instance down, so it does not keep the write key.
            RunningWriteKeys.Claim.NOW -> runCatching { startCore() }.onFailure { shutdown() }.getOrThrow()
            RunningWriteKeys.Claim.AFTER_RELEASE -> {
                waitingCalls = ArrayDeque()
                logger.info(
                    "Analytics(core): An instance for this write key that shut down still closes its store. " +
                        "This instance queues every call and starts after the close."
                )
            }
        }
        // A platform type marks itself at the end of its own constructor, so a wrapper SDK never finds a half-built instance.
        if (!isAnalyticsShutdown && this::class == Analytics::class) RunningWriteKeys.markStarted(this)
    }

    private fun startCore() {
        runForBaseTypeOnly()
        processEvents(storeAnonymousId())
        isIdentityLoaded = true
        setup()
    }

    /**
     * Queues [call] while the instance waits for an earlier instance for its write key to close its store.
     * Returns `true` when it queued [call]; the caller then returns at once.
     */
    @InternalRudderApi
    protected fun queueUntilStarted(call: () -> Unit): Boolean {
        if (!isWaitingForWriteKey) return false
        val waitingCall = WaitingCall(call, DateTimeUtils.now())
        return synchronized(waitingCallsLock) {
            waitingCalls?.addLast(waitingCall) != null
        }
    }

    /**
     * Returns `true` while the instance waits for an earlier instance for its write key to close its store.
     */
    @InternalRudderApi
    protected val isWaitingForWriteKey: Boolean
        get() = waitingCalls != null && startingThread !== Thread.currentThread()

    /**
     * Runs [start] when the instance may start after it waited for its write key. A platform type picks the thread.
     */
    @InternalRudderApi
    protected open fun launchStartAfterWait(start: () -> Unit) {
        analyticsScope.launch(analyticsDispatcher) { start() }
    }

    internal fun onWriteKeyReleased() {
        logger.info("Analytics(core): The earlier instance for this write key closed its store. This instance starts.")
        launchStartAfterWait(::startAfterWait)
    }

    private fun startAfterWait() {
        startingThread = Thread.currentThread()
        try {
            safelyExecute(
                block = { startCore() },
                onException = {
                    logger.error("Analytics(core): The start failed. This instance shuts down.", it)
                    shutdown()
                },
            )
            while (true) {
                val waitingCall = takeNextWaitingCall() ?: break
                replayedCallTime = waitingCall.time
                safelyExecute(
                    block = { waitingCall.run() },
                    onException = { logger.error("Analytics(core): A queued call failed.", it) },
                )
                replayedCallTime = null
            }
        } finally {
            startingThread = null
        }
    }

    // Returns the next queued call, or ends the wait when the queue is empty.
    private fun takeNextWaitingCall(): WaitingCall? = synchronized(waitingCallsLock) {
        val next = waitingCalls?.removeFirstOrNull()
        if (next == null) waitingCalls = null
        next
    }

    private class WaitingCall(val run: () -> Unit, val time: String)

    private fun runForBaseTypeOnly() {
        if (this::class == Analytics::class) {
            LoggerAnalytics.setPlatformLogger(logger = KotlinLogger())
            connectivityState.dispatch(ConnectivityState.SetDefaultStateAction())
        }
    }

    // This should be invoked only if the platform type is mobile
    protected fun setupSourceConfig() {
        this.sourceConfigManager = provideSourceConfigManager(
            analytics = this,
            sourceConfigState = sourceConfigState
        ).apply {
            fetchCachedSourceConfigAndNotifyObservers()
            fetchSourceConfigAtLaunchAndNotifyObservers()
        }
    }

    /**
     * Keeps the binary signature that platform modules built against earlier versions call; it ignores [userIdentityState].
     */
    @Suppress("UnusedParameter")
    @Deprecated("The instance loads the user identity from its store.", level = DeprecationLevel.HIDDEN)
    protected constructor(
        configuration: Configuration,
        analyticsConfiguration: AnalyticsConfiguration,
        userIdentityState: State<UserIdentity>? = null,
    ) : this(configuration, analyticsConfiguration)

    /**
     * Secondary constructor for creating an `Analytics` instance with a default coroutine configuration.
     * The default configuration includes a coroutine scope with a SupervisorJob and a coroutine exception handler.
     *
     * @param configuration The configuration object defining settings such as write key, data plane URL, logger, etc.
     */
    constructor(configuration: Configuration) : this(
        configuration = configuration,
        analyticsConfiguration = provideAnalyticsConfiguration(configuration) { writeKey, logger ->
            when (configuration.storageType) {
                StorageType.IN_MEMORY -> provideInMemoryStorage(writeKey, logger)
                StorageType.FILE -> provideBasicStorage(writeKey, PlatformType.Server, logger)
            }
        },
    )

    /**
     * Tracks a custom event with the specified name, properties, and options.
     * This function constructs a `TrackEvent` event and processes it through the plugin chain.
     *
     * @param name The name of the event to be tracked.
     * @param properties A [Properties] object containing key-value pairs of event properties. Defaults to an empty JSON object.
     * @param options A [RudderOption] object to specify additional event options. Defaults to an empty RudderOption object.
     */
    @JvmOverloads
    fun track(name: String, properties: Properties = emptyJsonObject, options: RudderOption = RudderOption()) {
        logger.debug("Analytics(core): track() called with event='$name', properties=$properties, options=$options")
        if (!isAnalyticsActive() || queueUntilStarted { track(name, properties, options) }) return
        if (!isSourceEnabledWithLogging()) return

        val event = TrackEvent(
            event = name,
            properties = properties,
            options = options,
            userIdentityState = userIdentityState.value,
        )

        captureCreationState(event)

        processEventChannel.trySend(event).apply {
            if (isFailure) logger.warn("Analytics(core): Failed to enqueue track event — channel closed or full")
        }
    }

    /**
     * Record a custom screen view event with the specified screen name, category, properties, and options.
     * This function constructs a `ScreenEvent` event and processes it through the plugin chain.
     *
     * @param screenName The name of the screen to be tracked.
     * @param category The category of the screen to be tracked. Defaults to an empty string.
     * @param properties A [Properties] object containing key-value pairs of event properties. Defaults to an empty JSON object.
     * @param options A [RudderOption] object to specify additional event options. Defaults to an empty RudderOption object.
     */
    @JvmOverloads
    fun screen(
        screenName: String,
        category: String = String.empty(),
        properties: Properties = emptyJsonObject,
        options: RudderOption = RudderOption()
    ) {
        logger.debug(
            "Analytics(core): screen() called with " +
                "screenName='$screenName', category='$category', properties=$properties, options=$options"
        )
        if (!isAnalyticsActive() || queueUntilStarted { screen(screenName, category, properties, options) }) return
        if (!isSourceEnabledWithLogging()) return

        val updatedProperties = addNameAndCategoryToProperties(screenName, category, properties)

        val event = ScreenEvent(
            screenName = screenName,
            properties = updatedProperties,
            options = options,
            userIdentityState = userIdentityState.value,
        )

        captureCreationState(event)

        processEventChannel.trySend(event).apply {
            if (isFailure) logger.warn("Analytics(core): Failed to enqueue screen event — channel closed or full")
        }
    }

    /**
     * Add the user to a group.
     * This function constructs a `GroupEvent` event and processes it through the plugin chain.
     *
     * @param groupId Group ID you want your user to attach to
     * @param traits A [Traits] object containing key-value pairs of event traits. Defaults to an empty JSON object.
     * @param options A [RudderOption] object to specify additional event options. Defaults to an empty RudderOption object.
     */
    @JvmOverloads
    fun group(groupId: String, traits: Traits = emptyJsonObject, options: RudderOption = RudderOption()) {
        logger.debug("Analytics(core): group() called with groupId='$groupId', traits=$traits, options=$options")
        if (!isAnalyticsActive() || queueUntilStarted { group(groupId, traits, options) }) return
        if (!isSourceEnabledWithLogging()) return

        val event = GroupEvent(
            groupId = groupId,
            traits = traits,
            options = options,
            userIdentityState = userIdentityState.value,
        )

        captureCreationState(event)

        processEventChannel.trySend(event).apply {
            if (isFailure) logger.warn("Analytics(core): Failed to enqueue group event — channel closed or full")
        }
    }

    /**
     * The `identify` event allows you to identify a visiting user and associate their actions to that `userId`.
     * It also lets you record traits about the user like their name, email address, etc.
     *
     * @param userId The unique identifier for the user. Defaults to an empty string.
     * @param traits A [Traits] object containing key-value pairs of user traits. Defaults to an empty JSON object.
     * @param options A [RudderOption] object to specify additional event options. Defaults to an empty RudderOption object.
     */
    @JvmOverloads
    fun identify(userId: String = String.empty(), traits: Traits = emptyJsonObject, options: RudderOption = RudderOption()) {
        logger.debug("Analytics(core): identify() called with userId='$userId', traits=$traits, options=$options")
        if (!isAnalyticsActive() || queueUntilStarted { identify(userId, traits, options) }) return

        if (!this.userId.isNullOrEmpty() && this.userId != userId) {
            reset()
        }

        userIdentityState.dispatch(
            SetUserIdAndTraitsAction(
                newUserId = userId,
                newTraits = traits,
                logger = logger,
            )
        )
        analyticsScope.launch(keyValueStorageDispatcher) {
            userIdentityState.value.storeUserIdAndTraits(
                storage = storage
            )
        }

        if (!isSourceEnabledWithLogging()) return

        val event = IdentifyEvent(
            options = options,
            userIdentityState = userIdentityState.value,
        )

        captureCreationState(event)

        processEventChannel.trySend(event).apply {
            if (isFailure) logger.warn("Analytics(core): Failed to enqueue identify event — channel closed or full")
        }
    }

    /**
     * The `alias` event allows merging multiple identities of a known user into a single unified profile.
     *
     * This event is specifically designed for merging user identities and does not modify the user’s traits
     * or other common properties. It links the [newId] with the [previousId], enabling consistent tracking
     * across different identifiers for the same user.
     *
     * @param newId The new identifier to be associated with the user, representing the updated or primary user ID.
     * @param previousId The previous ID tied to the user, which may be a user-provided value or fall back on prior identifiers.
     * @param options A [RudderOption] object to specify additional event options. Defaults to an empty RudderOption object.
     */
    @JvmOverloads
    fun alias(newId: String, previousId: String = String.empty(), options: RudderOption = RudderOption()) {
        logger.debug("Analytics(core): alias() called with newId='$newId', previousId='$previousId', options=$options")
        if (!isAnalyticsActive() || queueUntilStarted { alias(newId, previousId, options) }) return

        val updatedPreviousId = userIdentityState.value.resolvePreferredPreviousId(previousId)
        userIdentityState.dispatch(
            SetUserIdForAliasEvent(newId = newId, logger = logger)
        )
        analyticsScope.launch(keyValueStorageDispatcher) {
            userIdentityState.value.storeUserId(storage = storage)
        }

        if (!isSourceEnabledWithLogging()) return

        val event = AliasEvent(
            previousId = updatedPreviousId,
            options = options,
            userIdentityState = userIdentityState.value,
        )

        captureCreationState(event)

        processEventChannel.trySend(event).apply {
            if (isFailure) logger.warn("Analytics(core): Failed to enqueue alias event — channel closed or full")
        }
    }

    // Runs on the caller's thread before the event is queued, so it records the state at creation.
    private fun captureCreationState(event: Event) {
        replayedCallTime?.let { event.originalTimestamp = it }
        captureReservedContext(event)
        event.createdInForeground = foregroundStateProvider?.invoke()
    }

    /**
     * Records the values the SDK asserts for its reserved context keys, on the caller's thread,
     * before the event is queued.
     *
     * The terminal guard re-asserts these keys after every customer plugin has run. Reading the
     * registry there would capture the decision in force at delivery rather than the one the
     * event was created under, so the values are taken here — the only point that unambiguously
     * means "when the event happened".
     */
    private fun captureReservedContext(event: Event) {
        if (reservedContextValues.isEmpty()) return

        val captured = SDKManagedContextKey.reservedKeys
            .mapNotNull { managedKey ->
                reservedContextValues[managedKey]?.current()?.let { managedKey.key to it }
            }
            .toMap()

        event.capturedReservedContext = captured.takeIf { it.isNotEmpty() }
    }

    /**
     * Flushes all pending events that are currently queued in the plugin chain.
     * This method specifically targets the `RudderStackDataPlanePlugin` to initiate the flush operation.
     */
    open fun flush() {
        logger.debug("Analytics(core): flush() called")
        if (!isAnalyticsActive() || queueUntilStarted { flush() } || !isSourceEnabledWithLogging()) return

        this.pluginChain.applyClosure {
            if (it is RudderStackDataplanePlugin) {
                it.flush()
            }
        }
    }

    /**
     * Shuts down the analytics instance, stopping all the operations, removing all the plugins and freeing up the resources.
     * All the events made up to the point of shutdown are written down on disk, but they are flushed only after next initialisation.
     *
     *  **NOTE**: This operation is irreversible. However, no saved data is lost in shutdown.
     */
    fun shutdown() {
        if (!isAnalyticsActive()) return
        isShutdownRequested = true
        if (queueUntilStarted { shutdown() }) return

        isAnalyticsShutdown = true
        logger.info("Analytics(core): Initiating shutdown")

        processEventChannel.close()
        processEventJob?.invokeOnCompletion {
            shutdownHook()
        } ?: shutdownHook()
    }

    private fun shutdownHook() {
        analyticsJob.invokeOnCompletion {
            // The write key stays held until the store closes, so a new instance for it never shares the store.
            try {
                closeAndCleanupStorage()
                logger.info("Analytics(core): Shutdown completed")
            } finally {
                RunningWriteKeys.release(this@Analytics)
            }
        }
        analyticsScope.launch {
            val dataplanePlugins = pluginChain.findAll(Plugin.PluginType.Terminal, RudderStackDataplanePlugin::class)
            this@Analytics.pluginChain.removeAll()
            // The scope cancel below stops the write loop, so the loop first stores the events that it already holds.
            dataplanePlugins.forEach { it.awaitStoredEvents() }
        }.invokeOnCompletion {
            analyticsScope.cancel()
        }
    }

    @OptIn(UseWithCaution::class)
    private fun closeAndCleanupStorage() {
        storage.run {
            close()
            if (isInvalidWriteKey) {
                delete()
            }
        }
    }

    /**
     * Sets up the initial plugin chain by adding the default plugins such as `PocPlugin`
     * and `RudderStackDataPlanePlugin`. This function is called during initialization.
     */
    private fun setup() {
        add(LibraryInfoPlugin())
        // Platform modules register the snapshot after their own context stampers. A base-type
        // instance has none, so it registers here, right after the only base key core stamps.
        if (this::class == Analytics::class) add(contextSnapshotPlugin)
        // Must stay ahead of all terminal delivery plugins — guards both cloud storage and device-mode fan-out.
        add(SchemaGuardPlugin())
        add(RudderStackDataplanePlugin())
    }

    /**
     * Adds a plugin to the plugin chain. Plugins can modify, enrich, or process events before they are sent to the server.
     *
     * @param plugin The plugin to be added to the plugin chain.
     */
    open fun add(plugin: Plugin) {
        logger.debug("Analytics(core): add() called with plugin=${plugin::class.simpleName}")
        if (!isAnalyticsActive() || queueUntilStarted { add(plugin) }) return

        this.pluginChain.add(plugin)
    }

    /**
     * Removes a plugin from the plugin chain.
     *
     * @param plugin The plugin to be removed from the plugin chain.
     */
    open fun remove(plugin: Plugin) {
        logger.debug("Analytics(core): remove() called with plugin=${plugin::class.simpleName}")
        if (!isAnalyticsActive() || queueUntilStarted { remove(plugin) }) return

        this.pluginChain.remove(plugin)
    }

    /**
     * Resets the user identity to its initial state.
     *
     * By default, this method:
     * - Generates a new anonymous ID (clears the existing one)
     * - Clears the user ID (sets it to empty string)
     * - Clears user traits (resets to empty JSON object)
     *
     * @param options Optional [ResetOptions] to override the default reset behavior.
     *                When provided, the `ResetEntries` configuration within these options
     *                allows selective control over which data entries are reset:
     *                - `anonymousId`: Controls whether to generate a new anonymous ID
     *                - `userId`: Controls whether to clear the user ID
     *                - `traits`: Controls whether to clear user traits
     *                If not provided, defaults to resetting all user data.
     */
    open fun reset(options: ResetOptions = ResetOptions()) {
        logger.debug("Analytics(core): reset() called")
        if (!isAnalyticsActive() || queueUntilStarted { reset(options) }) return

        userIdentityState.dispatch(ResetUserIdentityAction(options.entries))
        analyticsScope.launch(keyValueStorageDispatcher) {
            userIdentityState.value.resetUserIdentity(
                storage = storage,
                entries = options.entries
            )
        }
    }

    /**
     * Processes each event sequentially through the plugin chain and applies base data to the event.
     * All operations are executed within the `analyticsDispatcher` coroutine context.
     *
     * **NOTE**: This method can be called either before or after the initialization of all plugins (plugin setup occurs in the `init` method).
     * Events sent before this function is invoked will be queued and processed once this function is called, ensuring no events are lost.
     */
    private fun processEvents(anonymousIdPersistedJob: Job) {
        processEventJob = analyticsScope.launch(analyticsDispatcher) {
            anonymousIdPersistedJob.join()
            for (event in processEventChannel) {
                event.updateData(platform = getPlatformType())
                pluginChain.process(event)
            }
        }
    }

    override fun getPlatformType(): PlatformType = PlatformType.Server

    /**
     * Get the stored anonymous ID.
     *
     * The `analyticsInstance.anonymousId` is used to update and get the `anonymousID` value.
     * This ID is typically generated automatically to track users who have not yet been identified
     * (e.g., before they log in or sign up).
     *
     * **Note**: This returns null when the [Analytics] instance is shut down, or while it waits for its write key.
     *
     * Get the anonymousId:
     * ```kotlin
     * val anonymousId = analyticsInstance.anonymousId
     * ```
     */
    val anonymousId: String?
        get() {
            if (!isAnalyticsActive() || !isIdentityLoaded) return null
            return userIdentityState.value.anonymousId
        }

    /**
     * Get the user ID.
     *
     * The `analyticsInstance.userId` is used to get the `userId` value.
     * This ID is assigned when an identify event is made.
     *
     * This returns null when the analytics is shut down, or while it waits for its write key.
     *
     * Get the userId:
     * ```kotlin
     * val userId = analyticsInstance.userId
     * ```
     */
    val userId: String?
        get() {
            if (!isAnalyticsActive() || !isIdentityLoaded) return null
            return userIdentityState.value.userId
        }

    /**
     * Get the user traits.
     *
     * The `analyticsInstance.traits` is used to get the `traits` value.
     * These traits are assigned when an identify event is made.
     *
     * This returns null when the analytics is shut down, or while it waits for its write key.
     *
     * Get the traits:
     * ```kotlin
     * val traits = analyticsInstance.traits
     * ```
     */
    val traits: Traits?
        get() {
            if (!isAnalyticsActive() || !isIdentityLoaded) return null
            return userIdentityState.value.traits
        }

    private fun storeAnonymousId(): Job {
        return analyticsScope.launch(keyValueStorageDispatcher) {
            val anonymousId = userIdentityState.value.anonymousId
            if (storage.readString(StorageKeys.ANONYMOUS_ID, String.empty()) != anonymousId) {
                userIdentityState.value.storeAnonymousId(storage = storage)
            }
        }
    }
}

@VisibleForTesting
internal fun provideSourceConfigManager(analytics: Analytics, sourceConfigState: State<SourceConfig>) = SourceConfigManager(
    analytics = analytics,
    sourceConfigState = sourceConfigState
)
