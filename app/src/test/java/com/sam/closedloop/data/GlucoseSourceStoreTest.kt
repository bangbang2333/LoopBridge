package com.sam.closedloop.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlucoseSourceStoreTest {

    @Test
    fun missingOrInvalidSavedSourceDoesNotChooseTheFirstSupportedSource() {
        listOf(null, "", "removed-source", GlucoseSourceStore.UNSELECTED_ID).forEach { id ->
            assertNull(GlucoseSourceStore.sourceForSavedId(id))
        }
    }

    @Test
    fun everyExistingSavedSelectionIncludingSiliconQIsPreserved() {
        GlucoseSourceStore.supported().forEach { source ->
            assertEquals(source, GlucoseSourceStore.sourceForSavedId(source.id))
        }
    }

    @Test
    fun unselectedPresentationIsNotAnOutputSourceOrASelectableRow() {
        val unselected = GlucoseSourceStore.unselected
        assertEquals("未选择来源", unselected.name)
        assertTrue(unselected.packageName.isBlank())
        assertFalse(GlucoseSourceStore.isSupportedId(unselected.id))
        assertFalse(GlucoseSourceStore.isSupportedPackage(unselected.packageName))
        assertNull(GlucoseSourceStore.packageForId(unselected.id))
        assertFalse(GlucoseSourceStore.supported().contains(unselected))
    }

    @Test
    fun sourceStatusDistinguishesLiveEvidenceOfflineAdaptationAndPendingSources() {
        val groups = mapOf(
            GlucoseSourceStore.Verification.LIVE_NOTIFICATION to listOf(
                GlucoseSourceStore.SILICON_Q_ID,
                GlucoseSourceStore.SILICON_DYNAMIC_ID,
                GlucoseSourceStore.SILICON_HEALTH_ID,
                GlucoseSourceStore.OMRON_DYNAMIC_ID,
                GlucoseSourceStore.OUTAI_ID,
                GlucoseSourceStore.YUWELL_ID
            ),
            GlucoseSourceStore.Verification.APK_AND_OFFLINE_TESTS to listOf(
                GlucoseSourceStore.MICROTECH_ID,
                GlucoseSourceStore.MICROTECH_DONGTAI_ID,
                GlucoseSourceStore.SANNUO_ID,
                GlucoseSourceStore.BEIWEN_ID
            ),
            GlucoseSourceStore.Verification.PENDING to listOf(
                GlucoseSourceStore.COFOE_OUTAI_ID,
                GlucoseSourceStore.WONDFO_ID
            )
        )
        assertEquals(GlucoseSourceStore.supported().map { it.id }.toSet(), groups.values.flatten().toSet())
        groups.forEach { (verification, ids) ->
            ids.forEach { id -> assertEquals(id, verification, GlucoseSourceStore.verificationForId(id)) }
        }
    }

    @Test
    fun supportedSourcesUseRequestedMainlandUsageOrder() {
        assertEquals(
            listOf(
                GlucoseSourceStore.SILICON_Q_ID,
                GlucoseSourceStore.SILICON_DYNAMIC_ID,
                GlucoseSourceStore.SILICON_HEALTH_ID,
                GlucoseSourceStore.OMRON_DYNAMIC_ID,
                GlucoseSourceStore.OUTAI_ID,
                GlucoseSourceStore.YUWELL_ID,
                GlucoseSourceStore.MICROTECH_ID,
                GlucoseSourceStore.MICROTECH_DONGTAI_ID,
                GlucoseSourceStore.SANNUO_ID,
                GlucoseSourceStore.COFOE_OUTAI_ID,
                GlucoseSourceStore.WONDFO_ID,
                GlucoseSourceStore.BEIWEN_ID
            ),
            GlucoseSourceStore.supported().map { it.id }
        )
    }

    @Test
    fun newSourcesMapToInstalledApplicationPackages() {
        assertEquals(
            "com.sisensing.omlgs1",
            GlucoseSourceStore.packageForId(GlucoseSourceStore.OMRON_DYNAMIC_ID)
        )
        assertEquals(
            "com.ottai.tag.cofoe",
            GlucoseSourceStore.packageForId(GlucoseSourceStore.COFOE_OUTAI_ID)
        )
        assertEquals(
            "com.microtechmd.cgms",
            GlucoseSourceStore.packageForId(GlucoseSourceStore.MICROTECH_DONGTAI_ID)
        )
        assertEquals(
            "com.wondfohealth.cgm",
            GlucoseSourceStore.packageForId(GlucoseSourceStore.WONDFO_ID)
        )
        assertEquals(
            "com.microtech.aidexx.bw",
            GlucoseSourceStore.packageForId(GlucoseSourceStore.BEIWEN_ID)
        )
    }
}
