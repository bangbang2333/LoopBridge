package com.sam.closedloop.data

internal fun isMeaningfulSoundTitle(title: String?): Boolean {
    val normalized = title?.trim().orEmpty()
    val genericNames = setOf("audio", "music", "sound", "unknown", "未命名")
    return normalized.isNotBlank()
        && normalized != "自选铃声"
        && normalized != "自定义铃声"
        && normalized.lowercase() !in genericNames
        && !normalized.matches(Regex("(?i)(audio|music|sound)[:_-]?\\d+"))
        && !normalized.matches(Regex("(?i)(ringtone|notification|alarm|ring|tone)[:_-]?\\d+"))
        && !normalized.matches(Regex("[0-9._-]{6,}"))
}
