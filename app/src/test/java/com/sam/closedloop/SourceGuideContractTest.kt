package com.sam.closedloop

import com.sam.closedloop.data.GlucoseSourceStore
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceGuideContractTest {
    private val primarySurface = sequenceOf(
        File("src/main/java/com/sam/closedloop/PrimarySurface.kt"),
        File("app/src/main/java/com/sam/closedloop/PrimarySurface.kt")
    ).first(File::isFile).readText()

    private val drawableDirectory = sequenceOf(
        File("src/main/res/drawable-nodpi"),
        File("app/src/main/res/drawable-nodpi")
    ).first(File::isDirectory)

    private val vectorDrawableDirectory = sequenceOf(
        File("src/main/res/drawable"),
        File("app/src/main/res/drawable")
    ).first(File::isDirectory)

    private val sourceRowLayout = sequenceOf(
        File("src/main/res/layout/item_source_row.xml"),
        File("app/src/main/res/layout/item_source_row.xml")
    ).first(File::isFile).readText()

    @Test
    fun everySupportedGlucoseSourceHasItsOwnGuideImage() {
        val guideImages = linkedMapOf(
            GlucoseSourceStore.SILICON_Q_ID to "source_guide_silicon_q",
            GlucoseSourceStore.SILICON_DYNAMIC_ID to "source_guide_silicon_dynamic",
            GlucoseSourceStore.SILICON_HEALTH_ID to "source_guide_silicon_health",
            GlucoseSourceStore.OMRON_DYNAMIC_ID to "source_guide_omron_dynamic",
            GlucoseSourceStore.OUTAI_ID to "source_guide_outai",
            GlucoseSourceStore.YUWELL_ID to "source_guide_yuwell",
            GlucoseSourceStore.MICROTECH_ID to "source_guide_microtech",
            GlucoseSourceStore.MICROTECH_DONGTAI_ID to "source_guide_microtech_dongtai",
            GlucoseSourceStore.SANNUO_ID to "source_guide_sannuo",
            GlucoseSourceStore.COFOE_OUTAI_ID to "source_guide_cofoe_outai",
            GlucoseSourceStore.WONDFO_ID to "source_guide_wondfo",
            GlucoseSourceStore.BEIWEN_ID to "source_guide_beiwen"
        )

        assertEquals(GlucoseSourceStore.supported().map { it.id }.toSet(), guideImages.keys)
        guideImages.values.forEach { resourceName ->
            assertTrue(primarySurface.contains("R.drawable.$resourceName"))
            assertTrue(
                File(drawableDirectory, "$resourceName.png").isFile ||
                    File(vectorDrawableDirectory, "$resourceName.xml").isFile
            )
        }
    }

    @Test
    fun guidesUseSharedUserFacingStepsAndTheInstalledSannuoAppName() {
        assertTrue(primarySurface.contains("允许动态血糖仪软件正常通知，并保持血糖通知常驻"))
        assertEquals("爱看健康", GlucoseSourceStore.SANNUO_NAME)
        assertTrue(primarySurface.contains("else -> source.name"))
    }

    @Test
    fun guideActionHasASeparatedTouchTarget() {
        assertTrue(sourceRowLayout.contains("android:minWidth=\"48dp\""))
        assertTrue(sourceRowLayout.contains("android:minHeight=\"40dp\""))
        assertTrue(sourceRowLayout.contains("android:layout_marginEnd=\"14dp\""))
    }
}
