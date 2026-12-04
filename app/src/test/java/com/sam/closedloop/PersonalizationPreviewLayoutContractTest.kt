package com.sam.closedloop

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalizationPreviewLayoutContractTest {
    @Test
    fun `personalization thumbnails keep the full square image area`() {
        val layout = projectFile("app/src/main/res/layout/activity_main.xml").readText()
        val previewBackground = projectFile(
            "app/src/main/res/drawable/bg_personalization_preview.xml"
        ).readText()

        assertFalse(previewBackground.contains("<padding"))
        assertEquals(8, layout.split("@drawable/bg_personalization_preview").size - 1)
        listOf(
            "glucoseBackgroundPreview",
            "appIconPreview",
            "profileGlucoseBackgroundPreview",
            "profileAppIconPreview"
        ).forEach { id ->
            val imageTag = layout.substringAfter("android:id=\"@+id/$id\"")
                .substringBefore("/>")
            assertTrue(imageTag.contains("android:layout_width=\"match_parent\""))
            assertTrue(imageTag.contains("android:layout_height=\"match_parent\""))
            assertTrue(imageTag.contains("android:background=\"@drawable/bg_personalization_preview\""))
            assertTrue(imageTag.contains("android:scaleType=\"centerCrop\""))
        }
    }

    private fun projectFile(path: String): File {
        val direct = File(path)
        if (direct.isFile) return direct
        return File("../$path")
    }
}
