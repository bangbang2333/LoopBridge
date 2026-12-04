package com.sam.closedloop.data

data class GlucoseReading(
    val id: Long,
    val sourcePackage: String,
    val valueMmolL: Double,
    val valueMgDl: Int,
    val measuredAtMillis: Long,
    val receivedAtMillis: Long,
    val trend: String?,
    val originalValueMmolL: Double = valueMmolL,
    val originalValueMgDl: Int = valueMgDl,
    val correctionOffsetMmolL: Double = 0.0
)
