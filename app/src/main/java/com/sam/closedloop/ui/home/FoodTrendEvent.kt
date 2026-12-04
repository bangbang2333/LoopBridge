package com.sam.closedloop.ui.home

data class FoodTrendEvent(
    val id: String,
    val occurredAtMillis: Long,
    val title: String,
    val itemNames: List<String>,
    val caloriesKcal: Double,
    val carbohydratesGrams: Double
)
