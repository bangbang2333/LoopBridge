package com.sam.closedloop.notification

/**
 * Stable Android component identity retained across upgrades so notification-listener access
 * remains granted. The implementation lives in an R8-renamed superclass.
 */
class GlucoseNotificationListenerService : NotificationPipelineService()
