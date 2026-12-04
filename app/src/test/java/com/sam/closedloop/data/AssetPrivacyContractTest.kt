package com.sam.closedloop.data

import java.io.File
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssetPrivacyContractTest {

    @Test
    fun `packaged jpeg sources do not retain device metadata`() {
        val resourceRoot = locateResourceRoot()
        val jpegFiles = resourceRoot.walkTopDown()
            .filter { it.isFile && it.extension.lowercase() in setOf("jpg", "jpeg") }
            .toList()

        assertTrue("Expected at least one JPEG guide image", jpegFiles.isNotEmpty())
        jpegFiles.forEach { image ->
            val binaryText = String(image.readBytes(), StandardCharsets.ISO_8859_1)
            assertFalse("${image.name} retains an EXIF header", binaryText.contains("Exif"))
            assertFalse(
                "${image.name} retains an Android firmware fingerprint",
                Regex("""Android [A-Za-z0-9_-]+_[0-9]+(?:\.[0-9]+)+""")
                    .containsMatchIn(binaryText)
            )
            assertFalse(
                "${image.name} retains a device-generated image UUID",
                Regex(
                    """[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-""" +
                        """[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"""
                ).containsMatchIn(binaryText)
            )
        }
    }

    private fun locateResourceRoot(): File {
        val candidates = listOf(
            File("app/src/main/res"),
            File("src/main/res")
        )
        return candidates.firstOrNull(File::isDirectory)
            ?: error("Cannot locate Android resource directory")
    }
}
