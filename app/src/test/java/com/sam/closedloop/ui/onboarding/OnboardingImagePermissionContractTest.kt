package com.sam.closedloop.ui.onboarding

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingImagePermissionContractTest {
    @Test
    fun `personalization page introduces image settings without permission implementation copy`() {
        val source = primarySurface()

        assertTrue(source.contains("R.drawable.onboarding_step_06_media"))
        assertTrue(source.contains("并让通知栏显示自己的头像"))
        assertFalse(source.contains("需要设置图片时，闭环助手会检查并申请完整图片访问权限。"))
        assertFalse(source.contains("OnboardingAction.MEDIA_IMAGES"))
        assertFalse(source.contains("onboardingImagePermissionLauncher"))
    }

    @Test
    fun `personal image actions request images without video access`() {
        val surface = primarySurface()
        val permissions = projectFile(
            "app/src/main/java/com/sam/closedloop/permission/AppPermissionState.kt"
        ).readText()

        assertTrue(surface.contains("mediaPermissionLauncher.launch(AppPermissionState.mediaRequestPermissions())"))
        assertTrue(surface.contains("choosePersonalImage(PersonalImageTarget.T0)"))
        assertTrue(surface.contains("choosePersonalImage(PersonalImageTarget.T1)"))
        assertTrue(surface.contains("choosePersonalImage(PersonalImageTarget.T3)"))
        assertTrue(surface.contains("choosePersonalImage(PersonalImageTarget.T2)"))
        assertTrue(permissions.contains("Manifest.permission.READ_MEDIA_IMAGES"))
        assertFalse(permissions.contains("Manifest.permission.READ_MEDIA_VIDEO"))
        assertTrue(permissions.contains("Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED"))
        assertTrue(permissions.contains("Manifest.permission.READ_EXTERNAL_STORAGE"))
    }

    @Test
    fun `permission result reports media state and opens picker for full or partial access`() {
        val source = primarySurface()
        val chooseBlock = source
            .substringAfter("private fun choosePersonalImage(target: PersonalImageTarget)")
            .substringBefore("private fun handlePickedImage")
        val resultBlock = source
            .substringAfter("private val mediaPermissionLauncher")
            .substringBefore("private val glucoseAlertSoundPickerLauncher")

        assertTrue(chooseBlock.contains("access == AppPermissionState.MediaAccess.FULL"))
        assertTrue(resultBlock.contains("AppPermissionState.canOpenMediaPicker(access)"))
        assertTrue(resultBlock.contains("launchImagePicker()"))
        assertTrue(resultBlock.contains("未允许相册访问，无法选择图片"))
        assertFalse(resultBlock.contains("showFullImageAccessRequired"))
        assertFalse(source.contains("pendingImagePermissionSettingsReturn"))
        assertFalse(source.contains("需要允许访问全部照片"))
        assertFalse(source.contains("media_permission_deny_count"))
        assertFalse(source.contains("已跳过权限，可正常设置图片"))
    }

    @Test
    fun `approved onboarding illustration is packaged`() {
        assertTrue(
            projectFile("app/src/main/res/drawable-nodpi/onboarding_step_06_media.png").isFile
        )
    }

    private fun primarySurface(): String = projectFile(
        "app/src/main/java/com/sam/closedloop/PrimarySurface.kt"
    ).readText()

    private fun projectFile(path: String): File {
        val direct = File(path)
        if (direct.isFile) return direct
        return File("../$path")
    }
}
