package com.sam.closedloop.ui.model

enum class TrendRange(val hours: Int, val label: String) {
    H1(1, "1H"),
    H3(3, "3H"),
    H6(6, "6H"),
    H12(12, "12H"),
    H24(24, "24H")
}
