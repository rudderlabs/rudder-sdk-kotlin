package com.rudderstack.sdk.kotlin.core.internals.utils

import com.rudderstack.sdk.kotlin.core.Analytics
import java.lang.ref.WeakReference

/**
 * The write keys that a running instance in this process holds.
 *
 * Two instances for one write key can share one store, and break each other's uploads.
 * So one write key has at most one running instance.
 * A weak reference frees the write key of an instance that the garbage collector removed.
 */
@InternalRudderApi
object RunningWriteKeys {

    // A plain map under one lock, because the atomic ConcurrentHashMap operations need Android API 24.
    // For each write key: the instance that uses the store, then the instances that wait for it, in order.
    private val instances = HashMap<String, MutableList<Holder>>()

    /**
     * Returns the instance for [writeKey] after its constructor completes, or `null`. A wrapper SDK uses it to share a native instance.
     */
    fun find(writeKey: String): Analytics? = synchronized(instances) {
        instances[writeKey]?.lastOrNull()?.takeIf { it.started }?.analytics?.takeUnless { it.isShutdownRequested }
    }

    /**
     * Lets [find] return [analytics], and lets [analytics] start after a wait. The most derived type of [analytics] must call it at the end of its constructor.
     */
    fun markStarted(analytics: Analytics) {
        val next = synchronized(instances) {
            val holders = instances[analytics.configuration.writeKey] ?: return
            holders.firstOrNull { it.analytics === analytics }?.started = true
            takeNextToStart(holders)
        }
        next?.onWriteKeyReleased()
    }

    /**
     * Records [analytics] for its write key, and returns when [analytics] may use the store.
     */
    internal fun claim(analytics: Analytics): Claim {
        val writeKey = analytics.configuration.writeKey
        var next: Analytics? = null
        val claim = synchronized(instances) {
            val holders = instances.getOrPut(writeKey) { mutableListOf() }
            next = takeNextToStart(holders)
            val last = holders.lastOrNull()?.analytics
            when {
                last != null && !last.isShutdownRequested -> Claim.REFUSED
                holders.isEmpty() -> Claim.NOW.also { holders += Holder(analytics, usesStore = true) }
                else -> Claim.AFTER_RELEASE.also { holders += Holder(analytics, usesStore = false) }
            }
        }
        next?.onWriteKeyReleased()
        return claim
    }

    /**
     * Frees the write key of [analytics] after [analytics] closes its store, and lets the next waiting instance start.
     */
    internal fun release(analytics: Analytics) {
        val next = synchronized(instances) {
            val writeKey = analytics.configuration.writeKey
            val holders = instances[writeKey] ?: return
            holders.removeAll { it.analytics === analytics }
            takeNextToStart(holders).also { if (holders.isEmpty()) instances.remove(writeKey) }
        }
        next?.onWriteKeyReleased()
    }

    // Returns the first instance when it waited for the store and its constructor completed; the caller starts it outside the lock.
    private fun takeNextToStart(holders: MutableList<Holder>): Analytics? {
        holders.removeAll { it.analytics == null }
        val first = holders.firstOrNull()?.takeIf { !it.usesStore && it.started } ?: return null
        first.usesStore = true
        return first.analytics
    }

    /**
     * When a new instance may use the store of its write key.
     */
    internal enum class Claim {
        /** No other instance uses the store. */
        NOW,

        /** An instance that shut down still closes the store. */
        AFTER_RELEASE,

        /** A running instance holds the write key. */
        REFUSED,
    }

    private class Holder(analytics: Analytics, var usesStore: Boolean) {
        private val reference = WeakReference(analytics)
        val analytics: Analytics? get() = reference.get()
        var started = false
    }
}
