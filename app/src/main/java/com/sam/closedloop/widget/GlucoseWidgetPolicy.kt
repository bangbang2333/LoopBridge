package com.sam.closedloop.widget

import com.sam.closedloop.health.BridgeHealthEvaluator

internal object GlucoseWidgetPolicy {
    enum class Tone {
        NORMAL,
        WAITING,
        PROBLEM
    }

    data class Decision(
        val statusText: String,
        val tone: Tone,
        val showReading: Boolean
    )

    fun decide(
        locallyAuthorized: Boolean,
        restricted: Boolean,
        listenerState: BridgeHealthEvaluator.ListenerState?,
        glucoseState: BridgeHealthEvaluator.GlucoseState?,
        overallState: BridgeHealthEvaluator.OverallState?,
        sourceSelected: Boolean = true
    ): Decision {
        if (!locallyAuthorized) {
            return Decision("需要激活", Tone.PROBLEM, showReading = false)
        }
        if (restricted) {
            return Decision("需要处理", Tone.PROBLEM, showReading = false)
        }
        if (!sourceSelected) {
            return Decision("请选择动态来源", Tone.WAITING, showReading = false)
        }

        val readingUsable = glucoseState == BridgeHealthEvaluator.GlucoseState.FRESH ||
            glucoseState == BridgeHealthEvaluator.GlucoseState.DELAYED
        if (readingUsable &&
            (listenerState == BridgeHealthEvaluator.ListenerState.STARTING ||
                listenerState == BridgeHealthEvaluator.ListenerState.UNRESPONSIVE)
        ) {
            return if (glucoseState == BridgeHealthEvaluator.GlucoseState.DELAYED) {
                Decision("更新延迟", Tone.WAITING, showReading = true)
            } else {
                Decision("正在恢复", Tone.WAITING, showReading = true)
            }
        }

        return when (overallState) {
            BridgeHealthEvaluator.OverallState.NORMAL ->
                Decision("正常", Tone.NORMAL, showReading = readingUsable)

            BridgeHealthEvaluator.OverallState.WAITING ->
                Decision("读取中", Tone.WAITING, showReading = false)

            BridgeHealthEvaluator.OverallState.DELAYED ->
                Decision("更新延迟", Tone.WAITING, showReading = readingUsable)

            BridgeHealthEvaluator.OverallState.PROBLEM -> when {
                listenerState == BridgeHealthEvaluator.ListenerState.DISABLED ||
                    listenerState == BridgeHealthEvaluator.ListenerState.UNRESPONSIVE ->
                    Decision("需要处理", Tone.PROBLEM, showReading = false)

                glucoseState == BridgeHealthEvaluator.GlucoseState.SOURCE_DISCONNECTED ->
                    Decision("血糖仪连接中断", Tone.PROBLEM, showReading = false)

                glucoseState == BridgeHealthEvaluator.GlucoseState.SOURCE_UNAVAILABLE ->
                    Decision("血糖仪无可用数据", Tone.PROBLEM, showReading = false)

                glucoseState == BridgeHealthEvaluator.GlucoseState.INTERRUPTED ->
                    Decision("未读到新血糖", Tone.PROBLEM, showReading = false)

                else -> Decision("需要处理", Tone.PROBLEM, showReading = false)
            }

            null -> Decision("读取中", Tone.WAITING, showReading = false)
        }
    }
}
