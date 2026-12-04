package com.sam.closedloop

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat

open class SupportSurface : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (redirectIfFormallyRestricted(this)) return
        setContentView(R.layout.activity_help_center)
        findViewById<TextView>(R.id.helpBackButton).setOnClickListener { finish() }
        renderFaqs(findViewById(R.id.helpFaqContainer))
    }

    private fun renderFaqs(container: LinearLayout) {
        var currentCategory: String? = null
        FAQS.forEachIndexed { index, faq ->
            if (faq.category != currentCategory) {
                currentCategory = faq.category
                container.addView(TextView(this).apply {
                    text = faq.category
                    textSize = 15f
                    typeface = ResourcesCompat.getFont(this@SupportSurface, R.font.manrope_semibold)
                    setTextColor(ContextCompat.getColor(this@SupportSurface, R.color.green_primary))
                    setPadding(0, if (index == 0) 4 else 20, 0, 10)
                })
            }
            val item = layoutInflater.inflate(R.layout.item_help_faq, container, false)
            val row = item.findViewById<LinearLayout>(R.id.helpFaqQuestionRow)
            val question = item.findViewById<TextView>(R.id.helpFaqQuestion)
            val answer = item.findViewById<TextView>(R.id.helpFaqAnswer)
            val arrow = item.findViewById<TextView>(R.id.helpFaqArrow)
            question.text = faq.question
            answer.text = faq.answer
            var expanded = index == 0
            fun render() {
                answer.visibility = if (expanded) View.VISIBLE else View.GONE
                arrow.text = if (expanded) "－" else "＋"
            }
            row.setOnClickListener { expanded = !expanded; render() }
            render()
            container.addView(item)
        }
    }

    private data class Faq(val category: String, val question: String, val answer: String)

    companion object {
        private val FAQS = listOf(
            Faq("通知监听与血糖", "为什么权限显示开启，但首页没有最新血糖？", "系统设置里的“已开启”只代表授权标记，不一定代表监听服务已经实际连接。先确认所选动态血糖仪软件的血糖通知正在通知栏常驻；如果仍没有数据，请到系统设置中关闭闭环助手的通知使用权，等待约 2 秒后重新开启。"),
            Faq("通知监听与血糖", "覆盖安装或升级后没有数据，应该怎么处理？", "进入系统通知使用权设置，关闭闭环助手，等待约 2 秒后重新开启。返回应用后打开所选动态血糖仪软件，等待一条新的血糖通知。"),
            Faq("通知监听与血糖", "怎样确认通知监听已经正常？", "打开所选动态血糖仪软件并等待它更新一条血糖通知；闭环助手首页的最新血糖和时间应随之更新。"),
            Faq("通知监听与血糖", "所选动态血糖仪软件需要保持什么设置？", "请保持动态血糖仪软件已登录、设备连接正常，并让血糖通知常驻通知栏。不要禁止它发送通知。"),
            Faq("后台运行", "如何避免锁屏后或切到后台后停止？", "在手机设置中允许闭环助手后台运行，电池策略选择“不限制”或“允许后台活动”，并避免强制清理闭环助手和动态血糖仪软件。"),
            Faq("AAPS 广播", "首页有血糖，但 AAPS 没有数据怎么办？", "先开启 AAPS 广播，再到 AAPS → 配置生成器 → 血糖来源，选择“欧态-小欧生态”。"),
            Faq("隐私与数据", "血糖和个性化内容保存在哪里？", "血糖记录和个性化内容保存在本机。只有在你主动开启 AAPS 广播后，通过校验的血糖数据才会发送给当前设备上的兼容 AAPS 组件。"),
            Faq("权限说明", "为什么应用不能自动打开或切换通知使用权？", "通知使用权属于系统安全权限，安卓不允许应用替用户授予或撤销。闭环助手可以检测状态并尝试重连，但必要时仍需用户手动关闭后重新开启。")
        )
    }
}
