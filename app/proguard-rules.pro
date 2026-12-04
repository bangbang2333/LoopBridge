# Keep framework-instantiated notification listener and WorkManager entry points.
-keep class com.sam.closedloop.notification.GlucoseNotificationListenerService
-keep class com.sam.closedloop.notification.NotificationListenerWatchdogService
-keep class com.sam.closedloop.notification.HealthTaskCore {
    java.lang.Object doWork(kotlin.coroutines.Continuation);
}
