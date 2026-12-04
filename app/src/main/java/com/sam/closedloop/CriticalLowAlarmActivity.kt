package com.sam.closedloop

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.sam.closedloop.data.CriticalLowAlarmStore
import com.sam.closedloop.notification.GlucoseAlertManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CriticalLowAlarmActivity : AppCompatActivity() {
    private var receiverRegistered = false

    private val alertStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == GlucoseAlertManager.ACTION_ALERT_STATE_CHANGED) renderState()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = Color.parseColor("#9E2934")
        window.navigationBarColor = ContextCompat.getColor(this, R.color.page_bg)
        setContentView(R.layout.activity_critical_low_alarm)
        val isNight = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = !isNight
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = Unit
        })
        findViewById<TextView>(R.id.criticalLowAcknowledgeButton).apply {
            setOnClickListener {
                isEnabled = false
                text = "正在停止报警…"
                GlucoseAlertManager.requestCriticalAcknowledgement(this@CriticalLowAlarmActivity)
            }
        }
        renderState()
    }

    override fun onStart() {
        super.onStart()
        if (!receiverRegistered) {
            ContextCompat.registerReceiver(
                this,
                alertStateReceiver,
                IntentFilter(GlucoseAlertManager.ACTION_ALERT_STATE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            receiverRegistered = true
        }
    }

    override fun onResume() {
        super.onResume()
        renderState()
    }

    override fun onStop() {
        if (receiverRegistered) {
            unregisterReceiver(alertStateReceiver)
            receiverRegistered = false
        }
        super.onStop()
    }

    private fun renderState() {
        val state = CriticalLowAlarmStore.state(this)
        if (!state.active || state.acknowledged) {
            finishAndRemoveTask()
            return
        }
        findViewById<TextView>(R.id.criticalLowValueText).text =
            state.lastValueMmolL?.let { String.format(Locale.getDefault(), "%.1f", it) } ?: "--.-"
        findViewById<TextView>(R.id.criticalLowMeasuredAtText).text =
            state.lastMeasurementAt.takeIf { it > 0L }?.let {
                "血糖时间 ${SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(it))}"
            } ?: "血糖时间暂不可用"
        findViewById<TextView>(R.id.criticalLowAcknowledgeButton).apply {
            isEnabled = true
            text = "我知道了，停止报警"
        }
    }
}
