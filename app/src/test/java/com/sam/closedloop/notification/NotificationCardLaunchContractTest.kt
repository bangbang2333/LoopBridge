package com.sam.closedloop.notification

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationCardLaunchContractTest {
    @Test
    fun notificationCardReusesExistingMainActivity() {
        val source = projectFile(
            "app/src/main/java/com/sam/closedloop/notification/AssistantPersistentStatusNotification.kt"
        ).readText()
        val contentIntent = source.substringAfter("val contentIntent = PendingIntent.getActivity(")
            .substringBefore("val builder = NotificationCompat.Builder")

        assertTrue(contentIntent.contains("Intent.FLAG_ACTIVITY_CLEAR_TOP"))
        assertTrue(contentIntent.contains("Intent.FLAG_ACTIVITY_SINGLE_TOP"))

        val manifest = projectFile("app/src/main/AndroidManifest.xml").readText()
        val mainActivity = manifest.substringAfter("android:name=\".MainActivity\"")
            .substringBefore("</activity>")
        assertTrue(mainActivity.contains("android:launchMode=\"singleTop\""))
    }

    private fun projectFile(path: String): File {
        val direct = File(path)
        if (direct.exists()) return direct
        return File("..", path)
    }
}
