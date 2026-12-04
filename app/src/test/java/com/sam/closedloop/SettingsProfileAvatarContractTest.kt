package com.sam.closedloop

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsProfileAvatarContractTest {
    @Test
    fun `settings profile entry mirrors the saved avatar with a default fallback`() {
        val layout = projectFile("app/src/main/res/layout/activity_main.xml").readText()
        val surface = projectFile(
            "app/src/main/java/com/sam/closedloop/PrimarySurface.kt"
        ).readText()

        val avatarTag = layout.substringAfter(
            "android:id=\"@+id/settingsProfileAvatarImage\""
        ).substringBefore("/>")
        assertTrue(avatarTag.contains("android:layout_width=\"match_parent\""))
        assertTrue(avatarTag.contains("android:layout_height=\"match_parent\""))
        assertTrue(avatarTag.contains("android:background=\"@drawable/bg_avatar_circle\""))
        assertTrue(avatarTag.contains("android:clipToOutline=\"true\""))
        assertTrue(avatarTag.contains("android:scaleType=\"centerCrop\""))
        assertTrue(avatarTag.contains("android:visibility=\"gone\""))
        assertTrue(layout.contains("android:id=\"@+id/settingsProfileDefaultIcon\""))

        assertTrue(surface.contains("binding.settingsProfileAvatarImage.setImageBitmap(bitmap)"))
        assertTrue(surface.contains("binding.settingsProfileAvatarImage.visibility = View.VISIBLE"))
        assertTrue(surface.contains("binding.settingsProfileDefaultIcon.visibility = View.GONE"))
        assertTrue(surface.contains("binding.settingsProfileAvatarImage.visibility = View.GONE"))
        assertTrue(surface.contains("binding.settingsProfileDefaultIcon.visibility = View.VISIBLE"))
    }

    private fun projectFile(path: String): File {
        val direct = File(path)
        if (direct.isFile) return direct
        return File("../$path")
    }
}
