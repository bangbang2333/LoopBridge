package com.sam.closedloop

import android.content.Intent
import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

open class InfoSurface : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (redirectIfFormallyRestricted(this)) return
        setContentView(R.layout.activity_about)
        findViewById<TextView>(R.id.aboutBackButton).setOnClickListener { finish() }
        findViewById<TextView>(R.id.aboutVersion).text = "单机版 v${AppVersion.name(this)}"
        findViewById<TextView>(R.id.aboutUpdateStatus).text = "数据保存在本机，可离线使用"
        findViewById<TextView>(R.id.aboutSetupGuideButton).setOnClickListener {
            startActivity(Intent(this, MainActivity::class.java).apply {
                action = PrimarySurface.ACTION_SHOW_SETUP_GUIDE
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            })
            finish()
        }
    }
}
