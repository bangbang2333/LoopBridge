package com.sam.closedloop.ui.home

/** Keeps the glucose inspection card in one stable vertical band while the selection moves. */
internal object TrendReadingCardPlacementPolicy {
    fun top(
        plotTop: Float,
        plotBottom: Float,
        cardHeight: Float,
        margin: Float
    ): Float {
        val preferredTop = plotTop + margin
        val latestTop = (plotBottom - cardHeight - margin).coerceAtLeast(plotTop)
        return preferredTop.coerceAtMost(latestTop)
    }
}
