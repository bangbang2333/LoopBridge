package com.sam.closedloop.health

/** Keeps user actions aligned with the layer that current evidence says needs attention. */
object BridgeRecoveryUiPolicy {
    enum class Action {
        NONE,
        LISTENER_SETTINGS,
        REFRESH_ASSISTANT,
        OPEN_SOURCE
    }

    fun action(health: BridgeHealthEvaluator.Snapshot): Action = when {
        !health.sourceSelected -> Action.NONE
        health.listenerState == BridgeHealthEvaluator.ListenerState.DISABLED ||
            health.listenerState == BridgeHealthEvaluator.ListenerState.UNRESPONSIVE ->
            Action.LISTENER_SETTINGS
        health.listenerState == BridgeHealthEvaluator.ListenerState.STARTING -> Action.NONE
        health.glucoseState == BridgeHealthEvaluator.GlucoseState.FRESH -> Action.NONE
        health.glucoseState == BridgeHealthEvaluator.GlucoseState.SOURCE_DISCONNECTED ||
            health.glucoseState == BridgeHealthEvaluator.GlucoseState.SOURCE_UNAVAILABLE ->
            Action.OPEN_SOURCE
        health.glucoseState == BridgeHealthEvaluator.GlucoseState.DELAYED ||
            health.glucoseState == BridgeHealthEvaluator.GlucoseState.INTERRUPTED ->
            Action.REFRESH_ASSISTANT
        health.glucoseState == BridgeHealthEvaluator.GlucoseState.WAITING ||
            health.sourceNotificationRecentlyConfirmed -> Action.REFRESH_ASSISTANT
        else -> Action.NONE
    }

    fun statusSummary(health: BridgeHealthEvaluator.Snapshot): String = when {
        !health.sourceSelected -> "未选择来源"
        health.listenerState == BridgeHealthEvaluator.ListenerState.DISABLED -> "等待授权"
        health.listenerState == BridgeHealthEvaluator.ListenerState.STARTING -> "正在连接"
        health.listenerState == BridgeHealthEvaluator.ListenerState.UNRESPONSIVE ->
            "助手读取异常"
        health.glucoseState == BridgeHealthEvaluator.GlucoseState.FRESH -> "读取正常"
        health.glucoseState == BridgeHealthEvaluator.GlucoseState.SOURCE_DISCONNECTED ||
            health.glucoseState == BridgeHealthEvaluator.GlucoseState.SOURCE_UNAVAILABLE ->
            "血糖源异常"
        health.glucoseState == BridgeHealthEvaluator.GlucoseState.DELAYED ||
            health.glucoseState == BridgeHealthEvaluator.GlucoseState.INTERRUPTED ->
            "未读到新血糖"
        else -> "正在读取"
    }

    fun actionLabel(action: Action): String = when (action) {
        Action.LISTENER_SETTINGS -> "去修复"
        Action.REFRESH_ASSISTANT -> "重新读取"
        Action.OPEN_SOURCE -> "打开血糖软件"
        Action.NONE -> "知道了"
    }
}
