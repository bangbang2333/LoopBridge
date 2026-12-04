package com.sam.closedloop.notification

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Keeps offline signed rule inputs mechanically aligned with the transitional built-in profiles.
 *
 * Normal test runs only validate the schema projection. Supplying
 * `LOOPBRIDGE_VENDOR_RULE_PROFILE_OUTPUT=/absolute/empty/directory` additionally writes the
 * reviewed JSON inputs outside the repository; test sources are never packaged into the APK.
 */
class VendorRuleProfileExportToolTest {
    @Test
    fun `all built in profiles project to the exact signed schema`() {
        val profiles = BuiltInGlucoseProfiles.all()
        assertEquals(12, profiles.size)
        profiles.forEach { profile ->
            val document = profile.toSignedProfileJson()
            assertEquals((0..17).map(Int::toString).toSet(), document.keySet())
            assertEquals(profile.contentSource.ordinal, document.get("0").asInt)
            assertEquals(profile.liveShapeMode.ordinal, document.get("8").asInt)
            assertEquals(profile.ambiguityPolicy.ordinal, document.get("17").asInt)
        }

        val outputPath = System.getenv(OUTPUT_ENV)?.trim().orEmpty()
        if (outputPath.isEmpty()) return
        val outputDirectory = File(outputPath).absoluteFile
        require(!outputDirectory.exists() ||
            (outputDirectory.isDirectory && outputDirectory.list().isNullOrEmpty())) {
            "vendor rule profile output directory must be empty"
        }
        assertTrue(outputDirectory.mkdirs() || outputDirectory.isDirectory)
        val gson = GsonBuilder()
            .disableHtmlEscaping()
            .serializeNulls()
            .setPrettyPrinting()
            .create()
        profiles.sortedBy(DeclarativeGlucoseProfile::packageName).forEach { profile ->
            val output = File(outputDirectory, "${profile.packageName}.profile.json")
            check(output.createNewFile()) { "refusing to overwrite $output" }
            output.writeText(gson.toJson(profile.toSignedProfileJson()) + "\n", Charsets.UTF_8)
        }
    }

    private fun DeclarativeGlucoseProfile.toSignedProfileJson(): JsonObject = JsonObject().apply {
        addProperty("0", contentSource.ordinal)
        addNullableInt("1", fallbackContentSource?.ordinal)
        addProperty("2", fallbackCondition.ordinal)
        addProperty("3", normalizeChineseDayPeriod)
        addProperty("4", timeParserMode.ordinal)
        addProperty("5", relativeTimeReferenceMode.ordinal)
        addProperty("6", fingerprintMode.ordinal)
        addNullableString("7", unavailablePattern?.expression)
        addProperty("8", liveShapeMode.ordinal)
        addNullableInt("9", notificationId)
        addNullableString("10", notificationChannelId)
        addNullableString("11", livePattern?.expression)
        add("12", trendTextMap.toJson())
        add("13", trendViewMap.toJson())
        add("14", trendResourceViewNames.toJson())
        addNullableString(
            "15",
            trendResourceType.takeIf {
                trendResourceViewNames.isNotEmpty() && trendResourceMap.isNotEmpty()
            }
        )
        add("16", trendResourceMap.toJson())
        addProperty("17", ambiguityPolicy.ordinal)
    }

    private fun JsonObject.addNullableInt(name: String, value: Int?) {
        if (value == null) add(name, JsonNull.INSTANCE) else addProperty(name, value)
    }

    private fun JsonObject.addNullableString(name: String, value: String?) {
        if (value == null) add(name, JsonNull.INSTANCE) else addProperty(name, value)
    }

    private fun Map<String, StandardTrend>.toJson(): JsonObject = JsonObject().also { result ->
        forEach { (name, trend) -> result.addProperty(name, trend.ordinal) }
    }

    private fun List<String>.toJson(): JsonArray = JsonArray().also { result ->
        forEach(result::add)
    }

    private companion object {
        const val OUTPUT_ENV = "LOOPBRIDGE_VENDOR_RULE_PROFILE_OUTPUT"
    }
}
