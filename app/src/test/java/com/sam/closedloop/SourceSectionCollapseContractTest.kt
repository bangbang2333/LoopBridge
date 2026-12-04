package com.sam.closedloop

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceSectionCollapseContractTest {
    private val primarySurface = sequenceOf(
        File("src/main/java/com/sam/closedloop/PrimarySurface.kt"),
        File("app/src/main/java/com/sam/closedloop/PrimarySurface.kt")
    ).first(File::isFile).readText()

    private val mainLayout = sequenceOf(
        File("src/main/res/layout/activity_main.xml"),
        File("app/src/main/res/layout/activity_main.xml")
    ).first(File::isFile).readText()

    @Test
    fun sourceSectionDefaultsToExpandedAndKeepsTheSelectedSourceVisibleWhenCollapsed() {
        assertTrue(primarySurface.contains("private var sourcesExpanded = true"))
        assertTrue(primarySurface.contains("getBoolean(STATE_SOURCES_EXPANDED, sourcesExpanded)"))
        assertTrue(primarySurface.contains("const val COLLAPSED_SOURCE_ROW_COUNT = 4"))
        assertTrue(primarySurface.contains("rows.take(COLLAPSED_SOURCE_ROW_COUNT - 1)"))
        assertTrue(primarySurface.contains("source.id == selectedId"))
        assertTrue(primarySurface.contains("source.id in collapsedSourceIds"))
        assertTrue(primarySurface.contains("updateSourceListVisibility()"))
    }

    @Test
    fun sourceSectionHasAnExplicitExpandAndCollapseControl() {
        assertTrue(mainLayout.contains("android:id=\"@+id/sourceListToggle\""))
        assertTrue(mainLayout.contains("android:layout_height=\"48dp\""))
        assertTrue(primarySurface.contains("sourcesExpanded = !sourcesExpanded"))
        assertTrue(primarySurface.contains("if (sourcesExpanded) \"收起\" else \"查看全部 ${'$'}{rows.size} 个来源\""))
        assertTrue(primarySurface.contains("\"查看全部 ${'$'}{rows.size} 个血糖数据来源\""))
    }
}
