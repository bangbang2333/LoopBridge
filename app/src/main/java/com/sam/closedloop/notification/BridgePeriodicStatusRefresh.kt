package com.sam.closedloop.notification

import android.os.SystemClock

/** Both services live in :bridge. Event-driven refreshes deliberately bypass this gate. */
internal object BridgePeriodicStatusRefresh {
    private val gate = PeriodicStatusRefreshGate()

    fun runIfDue(refresh: () -> Unit) {
        val ticket = gate.claim(SystemClock.elapsedRealtime()) ?: return
        var succeeded = false
        try {
            refresh()
            succeeded = true
        } finally {
            gate.finish(ticket, succeeded)
        }
    }
}

/** A failed or stalled owner cannot permanently suppress the other service's fallback. */
internal class PeriodicStatusRefreshGate {
    data class Ticket(val generation: Long, val startedAt: Long)
    private var generation = 0L
    private var active: Ticket? = null
    private var lastSuccessfulStart: Long? = null

    @Synchronized fun claim(now: Long): Ticket? {
        if (now < 0) return null
        if (active?.let { now >= it.startedAt && now - it.startedAt < INTERVAL } == true) return null
        if (lastSuccessfulStart?.let { now >= it && now - it < INTERVAL } == true) return null
        return Ticket(++generation, now).also { active = it }
    }

    @Synchronized fun finish(ticket: Ticket, succeeded: Boolean) {
        if (active != ticket) return
        if (succeeded) lastSuccessfulStart = ticket.startedAt
        active = null
    }

    private companion object { const val INTERVAL = 30_000L }
}
