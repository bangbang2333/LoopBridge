package com.sam.closedloop.album.ui

data class ImportExitPrompt(
    val title: String,
    val message: String,
    val continueLabel: String,
)

object ImportExitPolicy {
    fun prompt(total: Int, completed: Int, scanComplete: Boolean): ImportExitPrompt {
        require(total > 0) { "导入批次不能为空" }
        val safeCompleted = completed.coerceIn(0, total)
        return if (scanComplete) {
            ImportExitPrompt(
                title = "这批原图尚未保存",
                message = "返回将放弃本次导入的 $total 张原图。",
                continueLabel = "继续检查",
            )
        } else {
            ImportExitPrompt(
                title = "这批图片还没整理完",
                message = "已整理 $safeCompleted/$total 张。返回将放弃本次导入，确认放弃？",
                continueLabel = "继续整理",
            )
        }
    }
}
