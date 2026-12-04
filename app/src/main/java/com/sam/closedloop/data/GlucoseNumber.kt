package com.sam.closedloop.data

import kotlin.math.round

/** Values configured by the UI use a 0.1 mmol/L step; normalize persisted Float noise. */
internal fun Double.roundedToGlucoseTenth(): Double = round(this * 10.0) / 10.0
