package com.rudderstack.sdk.kotlin.android.plugins.sessiontracking

import com.rudderstack.sdk.kotlin.android.DEFAULT_SESSION_TIMEOUT_IN_MILLIS
import com.rudderstack.sdk.kotlin.android.SessionConfiguration
import com.rudderstack.sdk.kotlin.android.plugins.lifecyclemanagment.ActivityLifecycleObserver
import com.rudderstack.sdk.kotlin.android.plugins.lifecyclemanagment.ProcessLifecycleObserver
import com.rudderstack.sdk.kotlin.android.utils.addLifecycleObserver
import com.rudderstack.sdk.kotlin.android.utils.removeLifecycleObserver
import com.rudderstack.sdk.kotlin.core.Analytics
import com.rudderstack.sdk.kotlin.core.internals.statemanagement.State
import com.rudderstack.sdk.kotlin.core.internals.storage.Storage
import com.rudderstack.sdk.kotlin.core.internals.utils.DateTimeUtils
import com.rudderstack.sdk.kotlin.core.internals.utils.launchStoreWrite
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.properties.Delegates
import com.rudderstack.sdk.kotlin.android.Analytics as AndroidAnalytics

@Suppress("TooManyFunctions")
@OptIn(ExperimentalCoroutinesApi::class)
internal class SessionManager(
    // single thread dispatcher is required so that the session variables are updated (on storage) in a sequential manner.
    private val sessionDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
    private val analytics: Analytics,
    private val sessionConfiguration: SessionConfiguration
) {

    private val storage: Storage
        get() = analytics.storage
    private val sessionTrackingObserver = SessionTrackingObserver(this)

    private var sessionInfo: State<SessionInfo> = State(SessionInfo.initialState(storage))
    internal var sessionTimeout by Delegates.notNull<Long>()

    // The first foreground of a process applies the launch rules.
    private val isFirstForegroundPending = AtomicBoolean(true)
    private val isAutomaticTrackingActive = AtomicBoolean(false)

    // The app, foreground callbacks and background events change the session from different threads.
    private val sessionLock = Any()

    internal val sessionId
        get() = sessionInfo.value.sessionId
    private val lastActivityTime
        get() = sessionInfo.value.lastActivityTime
    internal val isSessionManual
        get() = sessionInfo.value.isSessionManual
    internal val isSessionStart
        get() = sessionInfo.value.isSessionStart
    internal val isSessionOngoing
        get() = sessionId != NO_SESSION_ID

    init {
        sessionTimeout = if (sessionConfiguration.sessionTimeoutInMillis >= 0) {
            sessionConfiguration.sessionTimeoutInMillis
        } else {
            analytics.logger.warn(
                "SessionManager: Session timeout (${sessionConfiguration.sessionTimeoutInMillis}ms) " +
                    "is negative. Defaulting to ${DEFAULT_SESSION_TIMEOUT_IN_MILLIS}ms"
            )
            DEFAULT_SESSION_TIMEOUT_IN_MILLIS
        }

        when {
            sessionConfiguration.automaticSessionTracking -> {
                // A manual session left by an earlier process is over; an automatic one starts on the first foreground.
                if (isSessionManual) clearSession()
                attachSessionTrackingObservers()
            }
            !isSessionManual -> {
                analytics.logger.debug(
                    "SessionManager: Ending session — both manual " +
                        "and automatic session tracking is disabled"
                )
                endSession()
            }
            else -> Unit
        }
    }

    /**
     * Starts a new session with the given session ID.
     *
     * @param sessionId The session ID to start the session with.
     * @param isSessionManual Flag to indicate if the session is manual or automatic. Defaults to `false`.
     * @param shouldUpdateIsSessionManual Flag to indicate if the `isSessionManual` should be updated. Defaults to `true`.
     */
    internal fun startSession(
        sessionId: Long,
        isSessionManual: Boolean = false,
        shouldUpdateIsSessionManual: Boolean = true
    ) {
        synchronized(sessionLock) {
            updateIsSessionStartIfChanged(true)
            if (shouldUpdateIsSessionManual) {
                updateIsSessionManualIfChanged(isSessionManual)
            }
            if (isSessionManual) {
                detachSessionTrackingObservers()
            }
            updateSessionId(sessionId)
            // A new session starts active now; a stale time would make the next foreground rotate it again.
            recordActivityNow()
        }
    }

    private fun updateSessionId(sessionId: Long) {
        sessionInfo.dispatch(SessionInfo.UpdateSessionIdAction(sessionId))
        withSessionDispatcher {
            sessionInfo.value.storeSessionId(sessionId, storage)
        }
    }

    private fun updateIsSessionManualIfChanged(isSessionManual: Boolean) {
        if (this.isSessionManual != isSessionManual) {
            sessionInfo.dispatch(SessionInfo.UpdateIsSessionManualAction(isSessionManual))
            withSessionDispatcher {
                sessionInfo.value.storeIsSessionManual(isSessionManual, storage)
            }
        }
    }

    internal fun updateIsSessionStartIfChanged(isSessionStart: Boolean) {
        if (this.isSessionStart != isSessionStart) {
            sessionInfo.dispatch(SessionInfo.UpdateIsSessionStartAction(isSessionStart))
            withSessionDispatcher {
                sessionInfo.value.storeIsSessionStart(isSessionStart, storage)
            }
        }
    }

    internal fun updateLastActivityTime() {
        synchronized(sessionLock) { recordActivityNow() }
    }

    private fun recordActivityNow() {
        val lastActivityTime = DateTimeUtils.getSystemCurrentTime()
        sessionInfo.dispatch(SessionInfo.UpdateLastActivityTimeAction(lastActivityTime))
        withSessionDispatcher {
            sessionInfo.value.storeLastActivityTime(lastActivityTime, storage)
        }
    }

    // Runs the plugin's per-event session steps as one unit, so no other thread changes the session midway.
    internal fun <T> withSessionLock(block: () -> T): T = synchronized(sessionLock, block)

    internal val isInForeground: Boolean
        get() = sessionTrackingObserver.isInForeground.get()

    internal val visibleSessionId: Long?
        get() {
            val session = sessionInfo.value
            if (session.sessionId == NO_SESSION_ID) return null
            if (session.isSessionManual) return session.sessionId

            val inForeground = isInForeground
            if (!countsAsUserActivity(inForeground)) return null
            // An expired session is replaced by the next background event, so it is no longer the current one.
            if (!inForeground && hasSessionTimedOut(session.lastActivityTime)) return null
            return session.sessionId
        }

    internal fun countsAsUserActivity(wasInForeground: Boolean): Boolean {
        return sessionConfiguration.includeBackgroundEventsInSession || wasInForeground
    }

    private fun maybeStartSessionOnFirstForeground() {
        if (shouldStartNewSessionOnFirstForeground()) {
            startSession(sessionId = generateSessionId(), isSessionManual = false)
        }
    }

    // The first foreground applies the launch rules; every later one only restarts a timed-out session.
    internal fun maybeStartSessionOnForeground() {
        synchronized(sessionLock) {
            // A callback already in flight when the app ended or took over the session must not restart it.
            if (!isAutomaticTrackingActive.get()) return
            if (isFirstForegroundPending.compareAndSet(true, false)) {
                maybeStartSessionOnFirstForeground()
            } else if (shouldStartNewSessionOnForeground()) {
                startSession(sessionId = generateSessionId(), isSessionManual = false)
            }
        }
    }

    // With background events included, a background event starts a new session when no live one exists.
    internal fun maybeStartSessionOnBackgroundEvent() {
        if (!sessionConfiguration.includeBackgroundEventsInSession) return

        synchronized(sessionLock) {
            if (!isAutomaticTrackingActive.get()) return
            if (!isSessionOngoing || isSessionManual || hasSessionTimedOut()) {
                startSession(sessionId = generateSessionId(), isSessionManual = false)
            }
        }
    }

    private fun attachSessionTrackingObservers() {
        isAutomaticTrackingActive.set(true)
        (analytics as? AndroidAnalytics)?.addLifecycleObserver(
            sessionTrackingObserver as ProcessLifecycleObserver
        )
        (analytics as? AndroidAnalytics)?.addLifecycleObserver(
            sessionTrackingObserver as ActivityLifecycleObserver
        )
    }

    internal fun detachSessionTrackingObservers() {
        isAutomaticTrackingActive.set(false)
        (analytics as? AndroidAnalytics)?.removeLifecycleObserver(
            sessionTrackingObserver as ProcessLifecycleObserver
        )
        (analytics as? AndroidAnalytics)?.removeLifecycleObserver(
            sessionTrackingObserver as ActivityLifecycleObserver
        )
    }

    internal fun refreshSession() {
        synchronized(sessionLock) {
            if (isSessionOngoing) {
                startSession(sessionId = generateSessionId(), shouldUpdateIsSessionManual = false)
            }
        }
    }

    internal fun endSession() {
        synchronized(sessionLock) {
            detachSessionTrackingObservers()
            clearSession()
        }
    }

    private fun clearSession() {
        sessionInfo.dispatch(SessionInfo.EndSessionAction)
        withSessionDispatcher {
            sessionInfo.value.removeSessionData(storage)
        }
    }

    private fun withSessionDispatcher(block: suspend () -> Unit) {
        analytics.launchStoreWrite(sessionDispatcher, block)
    }

    private fun shouldStartNewSessionOnForeground(): Boolean {
        return isSessionOngoing && !isSessionManual && hasSessionTimedOut()
    }

    private fun shouldStartNewSessionOnFirstForeground(): Boolean {
        return !isSessionOngoing || isSessionManual || hasSessionTimedOut()
    }

    /**
     * Determines whether the current session has expired.
     *
     * A session is considered timed out if the elapsed time since the last recorded
     * activity exceeds the configured session timeout.
     *
     * This method uses system current time. If the current system
     * time is earlier than the last activity time, it indicates that the clock has been tampered with.
     * In such cases, the session is treated as expired. Zero elapsed time does not count as expired, so two
     * events in the same millisecond stay in one session.
     *
     * @param lastActivityTime The last activity time to measure from. Defaults to the current session's.
     * @return `true` if the session has timed out, `false` otherwise.
     */
    private fun hasSessionTimedOut(lastActivityTime: Long = this.lastActivityTime): Boolean {
        val timeDifference = DateTimeUtils.getSystemCurrentTime() - lastActivityTime
        if (timeDifference < 0) {
            analytics.logger.warn(
                "SessionManager: Current system time is earlier than the last activity time." +
                    " This indicates potential clock tampering. Resetting the session"
            )
            return true
        }
        return timeDifference > sessionTimeout
    }

    internal fun generateSessionId(): Long {
        return TimeUnit.MILLISECONDS.toSeconds(DateTimeUtils.getSystemCurrentTime())
    }
}
