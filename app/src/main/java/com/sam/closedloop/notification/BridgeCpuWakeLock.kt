package com.sam.closedloop.notification

import android.content.Context
import android.os.PowerManager
import com.sam.closedloop.data.BridgeEventStore
import java.util.concurrent.Future
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Short, timeout-bounded CPU protection for one notification or recovery transaction.
 *
 * A foreground service raises process importance but does not require the CPU to stay awake all
 * day. Holding a PARTIAL_WAKE_LOCK for the complete listener lifetime increases battery and
 * thermal pressure, which is counterproductive on aggressive OEM power managers.
 */
object BridgeCpuWakeLock {
    private const val LOCK_TAG = "ClosedLoop:NotificationBridge"
    const val DEFAULT_TIMEOUT_MILLIS = 15_000L

    private val timeoutExecutor = ScheduledThreadPoolExecutor(1) { runnable ->
        Thread(runnable, "bridge-wake-lease-timeout").apply { isDaemon = true }
    }.apply { removeOnCancelPolicy = true }

    class Lease internal constructor(
        private val releaseAction: (String) -> Unit
    ) : AutoCloseable {
        private val released = AtomicBoolean(false)
        private val timeoutFuture = AtomicReference<Future<*>?>(null)

        internal fun attachTimeout(future: Future<*>) {
            if (!timeoutFuture.compareAndSet(null, future)) {
                runCatching { future.cancel(false) }
                return
            }
            // A fast explicit release or the timeout itself can win before schedule() returns.
            if (released.get()) cancelTimeout()
        }

        private fun cancelTimeout() {
            // Cancellation must never prevent the actual PowerManager lock from being released.
            runCatching { timeoutFuture.getAndSet(null)?.cancel(false) }
        }

        fun release(outcome: String) {
            if (released.compareAndSet(false, true)) {
                cancelTimeout()
                releaseAction(outcome)
            }
        }

        override fun close() = release("CLOSED")
    }

    /**
     * Acquires one timeout-bounded lease that may span a short Handler hand-off.
     *
     * This is reserved for correlated recovery transactions. The scheduled timeout closes the
     * lease even if a parser callback or Handler marker is never reached.
     */
    fun acquireLease(
        context: Context,
        trigger: String,
        correlationId: String,
        timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS
    ): Lease? {
        val appContext = context.applicationContext
        val boundedTimeout = timeoutMillis.coerceIn(1_000L, 60_000L)
        val safeTrigger = trigger.take(80)
        val safeCorrelationId = correlationId.take(100)
        val lock = runCatching {
            appContext.getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, LOCK_TAG).apply {
                    setReferenceCounted(false)
                    acquire(boundedTimeout)
                }
        }.onFailure { error ->
            recordLeaseEvent(
                appContext,
                "ACQUIRE_FAILED",
                "恢复事务短时 CPU 唤醒锁获取失败",
                mapOf(
                    "trigger" to safeTrigger,
                    "correlationId" to safeCorrelationId,
                    "timeoutMillis" to boundedTimeout,
                    "errorClass" to error.javaClass.name
                )
            )
        }.getOrNull() ?: return null

        val lease = Lease {
            val heldBeforeRelease = runCatching { lock.isHeld }.getOrDefault(false)
            runCatching { if (heldBeforeRelease) lock.release() }
                .onFailure { error ->
                    recordLeaseEvent(
                        appContext,
                        "RELEASE_FAILED",
                        "恢复事务短时 CPU 唤醒锁释放失败",
                        mapOf(
                            "trigger" to safeTrigger,
                            "correlationId" to safeCorrelationId,
                            "errorClass" to error.javaClass.name
                        )
                    )
                }
        }
        runCatching {
            lease.attachTimeout(timeoutExecutor.schedule(
                { lease.release("TIMEOUT") },
                boundedTimeout,
                TimeUnit.MILLISECONDS
            ))
        }.onFailure { error ->
            recordLeaseEvent(
                appContext,
                "TIMEOUT_SCHEDULING_FAILED",
                "恢复事务唤醒保护无法安排超时兜底，已立即安全释放",
                mapOf(
                    "trigger" to safeTrigger,
                    "correlationId" to safeCorrelationId,
                    "timeoutMillis" to boundedTimeout,
                    "errorClass" to error.javaClass.name
                )
            )
            lease.release("TIMEOUT_SCHEDULER_REJECTED")
            return null
        }
        return lease
    }

    fun <T> withLock(
        context: Context,
        trigger: String,
        timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
        block: () -> T
    ): T {
        val appContext = context.applicationContext
        val boundedTimeout = timeoutMillis.coerceIn(1_000L, 60_000L)
        val lock = runCatching {
            appContext.getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, LOCK_TAG).apply {
                setReferenceCounted(false)
                acquire(boundedTimeout)
            }
        }.onFailure { error ->
            BridgeEventStore.recordDetailed(
                appContext,
                "power",
                "wake_lock",
                "FAILED",
                "短时 CPU 唤醒锁获取失败：${error.javaClass.simpleName}",
                mapOf(
                    "trigger" to trigger,
                    "timeoutMillis" to boundedTimeout,
                    "errorClass" to error.javaClass.name
                )
            )
        }.getOrNull()

        return try {
            block()
        } finally {
            if (lock != null) {
                runCatching { if (lock.isHeld) lock.release() }
                    .onFailure { error ->
                        BridgeEventStore.recordDetailedThrottled(
                            context = appContext,
                            category = "power",
                            throttleKey = "wake_lock_release_${error.javaClass.name}",
                            stage = "wake_lock_release",
                            outcome = "FAILED",
                            summary = "短时 CPU 唤醒锁释放失败",
                            details = mapOf(
                                "trigger" to trigger,
                                "errorClass" to error.javaClass.name,
                                "timeoutMillis" to boundedTimeout
                            ),
                            minIntervalMillis = 5 * 60_000L
                        )
                    }
            }
        }
    }

    private fun recordLeaseEvent(
        context: Context,
        outcome: String,
        summary: String,
        details: Map<String, Any?>
    ) {
        runCatching {
            BridgeEventStore.recordDetailed(
                context,
                "power",
                "wake_lock_lease",
                outcome,
                summary,
                details
            )
        }
    }

}
