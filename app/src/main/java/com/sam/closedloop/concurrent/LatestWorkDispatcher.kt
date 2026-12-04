package com.sam.closedloop.concurrent

import java.util.concurrent.Executor

/** One running action and at most one pending action. Submitters never wait for rendering. */
internal class LatestWorkDispatcher(
    private val executor: Executor,
    private val onFailure: (Exception) -> Unit = {}
) {
    private val lock = Any()
    private var revision = 0L
    private var pending: Pair<Long, ((() -> Boolean) -> Unit)>? = null
    private var draining = false

    fun submit(action: (() -> Boolean) -> Unit): Boolean = synchronized(lock) {
        pending = ++revision to action
        if (!draining) {
            draining = true
            try { executor.execute(::drain) }
            catch (error: Exception) {
                draining = false
                pending = null
                runCatching { onFailure(error) }
                return@synchronized false
            }
        }
        true
    }

    private fun drain() {
        while (true) {
            val work = synchronized(lock) {
                pending?.also { pending = null } ?: run {
                    draining = false
                    return
                }
            }
            try { work.second { synchronized(lock) { revision == work.first } } }
            catch (error: Exception) { runCatching { onFailure(error) } }
        }
    }
}
