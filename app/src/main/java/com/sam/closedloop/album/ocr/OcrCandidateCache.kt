package com.sam.closedloop.album.ocr

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Derived OCR data. The original report remains the source of truth. */
object OcrCandidateCache {
    fun write(file: File, candidates: List<OcrCandidate>) {
        val payload = JSONArray().apply {
            candidates.forEach { candidate ->
                put(JSONObject().apply {
                    put("text", candidate.text)
                    put("top", candidate.topFraction.toDouble())
                    put("bottom", candidate.bottomFraction.toDouble())
                    put("confidence", candidate.confidence.toDouble())
                    put("left", candidate.leftFraction.toDouble())
                    put("right", candidate.rightFraction.toDouble())
                    put("tokens", JSONArray().apply {
                        candidate.tokens.forEach { token ->
                            put(JSONObject().apply {
                                put("text", token.text)
                                put("left", token.leftFraction.toDouble())
                                put("right", token.rightFraction.toDouble())
                                put("confidence", token.confidence.toDouble())
                            })
                        }
                    })
                })
            }
        }.toString()
        val temporary = File(file.parentFile, "${file.name}.tmp")
        temporary.writeText(payload, Charsets.UTF_8)
        check(temporary.renameTo(file) || run {
            temporary.copyTo(file, overwrite = true)
            temporary.delete()
        }) { "无法保存本地识别缓存" }
    }

    fun read(file: File): List<OcrCandidate> = runCatching {
        if (!file.isFile) return emptyList()
        val array = JSONArray(file.readText(Charsets.UTF_8))
        buildList {
            for (index in 0 until array.length()) {
                val item = array.getJSONObject(index)
                val text = item.optString("text").trim()
                if (text.isNotEmpty()) {
                    add(
                        OcrCandidate(
                            text = text,
                            topFraction = item.optDouble("top").toFloat().coerceIn(0f, 1f),
                            bottomFraction = item.optDouble("bottom").toFloat().coerceIn(0f, 1f),
                            confidence = item.optDouble("confidence", -1.0).toFloat(),
                            leftFraction = item.optDouble("left", 0.0).toFloat().coerceIn(0f, 1f),
                            rightFraction = item.optDouble("right", 1.0).toFloat().coerceIn(0f, 1f),
                            tokens = item.optJSONArray("tokens")?.let { tokens ->
                                buildList {
                                    for (tokenIndex in 0 until tokens.length()) {
                                        val token = tokens.getJSONObject(tokenIndex)
                                        val tokenText = token.optString("text").trim()
                                        if (tokenText.isNotEmpty()) {
                                            add(
                                                OcrToken(
                                                    text = tokenText,
                                                    leftFraction = token.optDouble("left", 0.0).toFloat().coerceIn(0f, 1f),
                                                    rightFraction = token.optDouble("right", 1.0).toFloat().coerceIn(0f, 1f),
                                                    confidence = token.optDouble("confidence", -1.0).toFloat(),
                                                ),
                                            )
                                        }
                                    }
                                }
                            }.orEmpty(),
                        ),
                    )
                }
            }
        }
    }.getOrDefault(emptyList())
}
