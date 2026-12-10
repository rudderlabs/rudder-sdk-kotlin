@file:Suppress("DEPRECATION")

package com.rudderstack.sdk.kotlin.android

import android.app.Activity
import androidx.navigation.NavController
import androidx.navigation.NavController.OnDestinationChangedListener
import com.rudderstack.sdk.kotlin.android.connectivity.AndroidConnectivityObserverPlugin
import com.rudderstack.sdk.kotlin.android.consent.ConsentManagementOptions
import com.rudderstack.sdk.kotlin.android.logger.AndroidLogger
import com.rudderstack.sdk.kotlin.android.models.consent.ConsentContextValue
import com.rudderstack.sdk.kotlin.android.models.consent.ConsentManagementState
import com.rudderstack.sdk.kotlin.android.models.consent.ConsentManagementState.Companion.normalized
import com.rudderstack.sdk.kotlin.android.models.consent.SetConsentAction
import com.rudderstack.sdk.kotlin.android.plugins.AndroidLifecyclePlugin
import com.rudderstack.sdk.kotlin.android.plugins.AppInfoPlugin
import com.rudderstack.sdk.kotlin.android.plugins.ConsentManagementPlugin
import com.rudderstack.sdk.kotlin.android.plugins.DeeplinkPlugin
import com.rudderstack.sdk.kotlin.android.plugins.DeviceInfoPlugin
import com.rudderstack.sdk.kotlin.android.plugins.LocaleInfoPlugin
import com.rudderstack.sdk.kotlin.android.plugins.NetworkInfoPlugin
import com.rudderstack.sdk.kotlin.android.plugins.OSInfoPlugin
import com.rudderstack.sdk.kotlin.android.plugins.ScreenInfoPlugin
import com.rudderstack.sdk.kotlin.android.plugins.SourceConfigRefreshPlugin
import com.rudderstack.sdk.kotlin.android.plugins.TimezoneInfoPlugin
import com.rudderstack.sdk.kotlin.android.plugins.devicemode.IntegrationPlugin
import com.rudderstack.sdk.kotlin.android.plugins.devicemode.IntegrationsManagementPlugin
import com.rudderstack.sdk.kotlin.android.plugins.lifecyclemanagment.ActivityLifecycleManagementPlugin
import com.rudderstack.sdk.kotlin.android.plugins.lifecyclemanagment.ProcessLifecycleManagementPlugin
import com.rudderstack.sdk.kotlin.android.plugins.screenrecording.ActivityTrackingPlugin
import com.rudderstack.sdk.kotlin.android.plugins.screenrecording.NavContext
import com.rudderstack.sdk.kotlin.android.plugins.screenrecording.NavControllerTrackingPlugin
import com.rudderstack.sdk.kotlin.android.plugins.sessiontracking.SessionTrackingPlugin
import com.rudderstack.sdk.kotlin.android.storage.provideAndroidStorage
import com.rudderstack.sdk.kotlin.android.utils.queueOnMainThread
import com.rudderstack.sdk.kotlin.core.Analytics
import com.rudderstack.sdk.kotlin.core.internals.logger.LoggerAnalytics
import com.rudderstack.sdk.kotlin.core.internals.models.SDKManagedContextKey
import com.rudderstack.sdk.kotlin.core.internals.models.reset.ResetOptions
import com.rudderstack.sdk.kotlin.core.internals.platform.Platform
import com.rudderstack.sdk.kotlin.core.internals.platform.PlatformType
import com.rudderstack.sdk.kotlin.core.internals.plugins.Plugin
import com.rudderstack.sdk.kotlin.core.internals.statemanagement.State
import com.rudderstack.sdk.kotlin.core.internals.utils.RunningWriteKeys
import com.rudderstack.sdk.kotlin.core.internals.utils.isAnalyticsActive
import com.rudderstack.sdk.kotlin.core.internals.utils.isSourceEnabled
import com.rudderstack.sdk.kotlin.core.provideAnalyticsConfiguration
import com.rudderstack.sdk.kotlin.android.models.reset.ResetEntries as AndroidResetEntry
import com.rudderstack.sdk.kotlin.android.models.reset.ResetOptions as AndroidResetOption

private const val MIN_SESSION_ID_LENGTH = 10

/**
 * `Analytics` class in the `com.rudderstack.android` package.
 *
 * This class extends the `Analytics` class from the `com.rudderstack.core` package, providing
 * additional functionality for analytics tracking and configuration on Android platform.
 *
 * ## Description
 * The `Analytics` class is used to initialize analytics tracking in an Android application using
 * RudderStack. It provides methods and properties inherited from the core `Analytics` class, which
 * can be configured using the provided `Configuration` object.
 *
 * @constructor Creates an instance of the `Analytics` class.
 *
 * @param configuration An instance of the `Configuration` class that specifies the settings for
 * initializing the analytics.
 *
 * ## Example
 * ```kotlin
 * val configuration = Configuration.Builder(context, "your_write_key")
 *     .trackLifecycleEvents(true)
 *     .recordScreenViews(true)
 *     .build()
 * val analytics = Analytics(configuration)
 * ```
 *
 * @see com.rudderstack.sdk.kotlin.core.Analytics
 */
class Analytics(
    configuration: Configuration,
) : Platform, Analytics(
    configuration,
    analyticsConfiguration = provideAnalyticsConfiguration(configuration) { writeKey, logger ->
        provideAndroidStorage(writeKey, configuration.application, PlatformType.Mobile, logger)
    },
) {

    private var navControllerTrackingPlugin: NavControllerTrackingPlugin? = null
    internal val activityLifecycleManagementPlugin = ActivityLifecycleManagementPlugin()
    internal val processLifecycleManagementPlugin = ProcessLifecycleManagementPlugin()
    private val integrationsManagementPlugin = IntegrationsManagementPlugin()
    private val sessionTrackingPlugin = SessionTrackingPlugin()

    /**
     * The `consentManagementState` is a [State] that manages the consent values for the analytics instance.
     */
    internal val consentManagementState = State(
        initialState = ConsentManagementState.initialState(configuration.consentManagement)
    )

    init {
        // The core does not start an instance whose write key another instance holds.
        if (isAnalyticsActive()) {
            if (configuration.consentManagement.enabled && !consentManagementState.value.active) {
                logger.info(
                    "Analytics(android): Consent management is enabled but no consent IDs were supplied; " +
                        "consent management is inactive for this session. Supply allowedConsentIds or " +
                        "deniedConsentIds in Configuration."
                )
            }
            // An instance that waits for its write key runs its start as the first queued call.
            if (!queueUntilStarted(::start)) start()
            RunningWriteKeys.markStarted(this)
        }
    }

    private fun start() {
        if (!isAnalyticsActive()) return
        // A failed start shuts the instance down, so it does not keep the write key.
        runCatching { setup() }.onFailure { shutdown() }.getOrThrow()
    }

    // A new main-thread task, so the observers that the start registers on the main thread attach before the queued calls run.
    override fun launchStartAfterWait(start: () -> Unit) {
        queueOnMainThread(start)
    }

    /**
     * Starts a new session with the given optional session ID.
     */
    @JvmOverloads
    fun startSession(sessionId: Long? = null) {
        logger.debug("Analytics(android): startSession() called with sessionId=${sessionId ?: "auto"}")
        if (!isAnalyticsActive()) return
        if (queueUntilStarted { startSession(sessionId) }) return

        if (sessionId != null && sessionId.toString().length < MIN_SESSION_ID_LENGTH) {
            logger.error("Analytics(android): Session Id should be at least $MIN_SESSION_ID_LENGTH digits")
            return
        }
        val newSessionId = sessionId ?: sessionTrackingPlugin.sessionManager.generateSessionId()
        sessionTrackingPlugin.sessionManager.startSession(sessionId = newSessionId, isSessionManual = true)
    }

    /**
     * Ends the current session.
     */
    fun endSession() {
        logger.debug("Analytics(android): endSession() called")
        if (!isAnalyticsActive()) return
        if (queueUntilStarted { endSession() }) return

        sessionTrackingPlugin.sessionManager.endSession()
    }

    /**
     * Updates the current consent state with the supplied values.
     *
     * The supplied lists fully replace the existing consent state — callers always pass the
     * complete current state, not a delta. An empty [ConsentManagementOptions] is rejected:
     * a warning is logged and the current consent state is left unchanged. To record that the
     * user refused everything, pass the refused categories in
     * [ConsentManagementOptions.deniedConsentIds].
     *
     * This method has no effect while consent management is disabled in [Configuration];
     * enabling consent management is a load-time decision.
     *
     * @param options The consent values to apply.
     */
    fun setConsent(options: ConsentManagementOptions) {
        logger.debug("Analytics(android): setConsent() called")
        if (!isAnalyticsActive()) return
        if (queueUntilStarted { setConsent(options) }) return

        if (!consentManagementState.value.active) {
            logger.warn(
                "Analytics(android): Consent management is not active; setConsent has no effect. " +
                    "Enable it in Configuration's consentManagement and provide at least one consent ID."
            )
            return
        }

        val allowed = options.allowedConsentIds.normalized()
        val denied = options.deniedConsentIds.normalized()
        if (allowed.isEmpty() && denied.isEmpty()) {
            logger.warn(
                "Analytics(android): setConsent requires at least one consent ID; the call has no effect. " +
                    "To deny every category, pass them in deniedConsentIds."
            )
            return
        }

        consentManagementState.dispatch(SetConsentAction(options))
    }

    /**
     * Resets the user identity to its initial state with Android-specific functionality.
     *
     * By default, this method:
     * - Generates a new anonymous ID (clears the existing one)
     * - Clears the user ID (sets it to empty string)
     * - Clears user traits (resets to empty JSON object)
     * - Refreshes the user session (Android-specific behavior)
     *
     * @param options Android-specific [ResetOptions] to override the default reset behavior.
     *                When provided, the `ResetEntries` configuration within these options
     *                allows selective control over which data entries are reset:
     *                - `anonymousId`: Controls whether to generate a new anonymous ID
     *                - `userId`: Controls whether to clear the user ID
     *                - `traits`: Controls whether to clear user traits
     *                - `session`: Controls whether to refresh the session (Android-specific)
     *                These options override the default behavior of resetting all user data.
     */
    override fun reset(options: ResetOptions) {
        logger.debug("Analytics(android): reset() called")
        if (!isAnalyticsActive()) return
        if (queueUntilStarted { reset(options) }) return

        if (options !is AndroidResetOption) {
            logger.debug("Analytics(android): The options should be of type Android ResetOptions")
        }

        super.reset(options)

        if ((options.entries as? AndroidResetEntry)?.session != false) {
            sessionTrackingPlugin.sessionManager.refreshSession()
        }

        if (!isSourceEnabled()) {
            logger.debug("Analytics(android): Skipping integrations reset — source is disabled")
            return
        }

        integrationsManagementPlugin.reset()
    }

    /**
     * Flushes all pending events that are currently queued in the plugin chain.
     * This method specifically targets the `RudderStackDataPlanePlugin` to initiate the flush operation.
     */
    override fun flush() {
        logger.debug("Analytics(android): flush() called")
        if (!isAnalyticsActive()) return
        if (queueUntilStarted { flush() }) return

        super.flush()

        integrationsManagementPlugin.flush()
    }

    /**
     * Tracks the destination changes for the given [NavController] and automatically sends screen events for it.
     *
     * ## Description
     * The [NavController] class is used to navigate in an app. Whenever a destination change occurs, it can be tracked
     * using [OnDestinationChangedListener]. This API uses [OnDestinationChangedListener] and activity's onStart callback to track destination
     * changes and sends automatic screen events for them.
     *
     * Note: This API will send screen events for the currentDestination when the app is foregrounded or when configuration
     * change occurs.
     *
     * ## Example
     * example code for Compose navigation:
     * ```
     * @Composable
     * fun SunflowerApp() {
     *     val navController = rememberNavController()
     *     LaunchedEffect("first_launch") {
     *         analytics.setNavigationDestinationsTracking(navController, this@MainActivity)
     *     }
     *
     *     SunFlowerNavHost(
     *         navController = navController
     *     )
     * }
     * ```
     * Example code for Fragment navigation:
     * ```
     * class MainActivity : AppCompatActivity() {
     *
     *    override fun onCreate(savedInstanceState: Bundle?) {
     *         super.onCreate(savedInstanceState)
     *
     *         val binding = ActivityMainBinding.inflate(layoutInflater)
     *         setContentView(binding.root)
     *
     *         // Get the navigation host fragment from this Activity
     *         val navHostFragment = supportFragmentManager
     *             .findFragmentById(R.id.nav_host_fragment) as NavHostFragment
     *         // Instantiate the navController using the NavHostFragment
     *         navController = navHostFragment.navController
     *         analytics.setNavigationDestinationsTracking(navController, this@MainActivity)
     *     }
     * }
     * ```
     * In case multiple [NavController]s are used, call this method for each of them.
     *
     * @param navController [NavController] to be tracked
     * @param activity [Activity] of the `NavHostFragment` or the parent composable in which [navController] is instantiated.
     */
    @Synchronized
    fun setNavigationDestinationsTracking(navController: NavController, activity: Activity) {
        logger.debug("Analytics(android): setNavigationDestinationsTracking() called")
        if (!isAnalyticsActive()) return
        if (queueUntilStarted { setNavigationDestinationsTracking(navController, activity) }) return

        if (navControllerTrackingPlugin == null) {
            navControllerTrackingPlugin = NavControllerTrackingPlugin().also {
                add(it)
            }
        }

        navControllerTrackingPlugin?.addContextAndObserver(
            navContext = NavContext(
                navController = navController,
                callingActivity = activity
            )
        )
    }

    /**
     * Adds a plugin to the plugin chain. Plugins can modify, enrich, or process events before they are sent to the server.
     *
     * **Note**: This API is also used to add an [IntegrationPlugin] which represents device mode integrations.
     *
     * @param plugin The plugin to be added to the plugin chain.
     */
    override fun add(plugin: Plugin) {
        logger.debug("Analytics(android): add() called with plugin=${plugin::class.simpleName}")
        if (!isAnalyticsActive()) return
        if (queueUntilStarted { add(plugin) }) return

        if (plugin is IntegrationPlugin) {
            integrationsManagementPlugin.addIntegration(plugin)
        } else {
            super.add(plugin)
        }
    }

    /**
     * Removes a plugin from the plugin chain.
     *
     * **Note**: This API is also used to remove an [IntegrationPlugin] which represents device mode integrations.
     *
     * @param plugin The plugin to be removed from the plugin chain.
     */
    override fun remove(plugin: Plugin) {
        logger.debug("Analytics(android): remove() called with plugin=${plugin::class.simpleName}")
        if (!isAnalyticsActive()) return
        if (queueUntilStarted { remove(plugin) }) return

        if (plugin is IntegrationPlugin) {
            integrationsManagementPlugin.removeIntegration(plugin)
        } else {
            super.remove(plugin)
        }
    }

    private fun setup() {
        LoggerAnalytics.setPlatformLogger(logger = AndroidLogger())
        reservedContextValues[SDKManagedContextKey.CONSENT_MANAGEMENT] = ConsentContextValue(this)
        add(ConsentManagementPlugin())
        add(AndroidConnectivityObserverPlugin(connectivityState))
        add(DeviceInfoPlugin())
        add(AppInfoPlugin())
        add(NetworkInfoPlugin())
        add(LocaleInfoPlugin())
        add(OSInfoPlugin())
        add(ScreenInfoPlugin())
        add(TimezoneInfoPlugin())
        add(sessionTrackingPlugin)
        // Must stay after all SDK context stampers so the snapshot records the SDK's own values.
        add(contextSnapshotPlugin)
        add(integrationsManagementPlugin)

        // Add these plugins at last in chain
        add(AndroidLifecyclePlugin())
        add(DeeplinkPlugin())
        add(ActivityTrackingPlugin())

        // adding lifecycle management plugins last so that lifecycle callbacks are invoked after all the observers in plugins are added.
        add(processLifecycleManagementPlugin)
        add(activityLifecycleManagementPlugin)

        // Setup source config
        setupSourceConfig()
        // Added after setupSourceConfig, because the lifecycle replays onStart to a new observer at once.
        add(SourceConfigRefreshPlugin())
    }

    override fun getPlatformType(): PlatformType = PlatformType.Mobile

    /**
     * Returns the current session ID, or `null` when there is no session. With `includeBackgroundEventsInSession`
     * off, an automatic session is not visible while the app is in the background, so this also returns `null` then.
     */
    val sessionId: Long?
        get() {
            if (!isAnalyticsActive() || isWaitingForWriteKey) return null
            return sessionTrackingPlugin.sessionManager.visibleSessionId
        }
}
