package com.sam.closedloop.notification

data class GlucoseNotification(
    val rawTitle: String?,
    val rawText: String?,
    val valueText: String,
    val arrowText: String?,
    val glucoseTimeText: String?,
    val sourcePackage: String,
    val postTimeMillis: Long,
    val readAtMillis: Long,
    val notificationKey: String? = null,
    val correctionApplied: Boolean = false,
    val correctionOffsetMmolL: Double = 0.0
)
