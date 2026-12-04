package com.sam.closedloop.permission

import com.sam.closedloop.data.GlucoseSourceStore
import java.util.concurrent.CancellationException

/** Local, bounded discovery. Preparing launch access never changes the selected glucose source. */
internal object SourceAppAccessPolicy {
    data class Installation(val firstInstallTime: Long, val enabled: Boolean)
    data class InstalledSource(val source: GlucoseSourceStore.Source, val installation: Installation)
    data class Discovery(val installed: List<InstalledSource>, val failedQueries: Int)

    fun discover(lookup: (String) -> Installation?): Discovery {
        var failures = 0
        val installed = GlucoseSourceStore.supported().mapNotNull { source ->
            val installation = try {
                lookup(source.packageName)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failures++
                null
            }
            installation?.let { InstalledSource(source, it) }
        }
        return Discovery(installed, failures)
    }

    fun shouldOfferAfterOnboarding(visited: Boolean, activityResumed: Boolean): Boolean =
        !visited && activityResumed

    // This records only an attempted open, never an inferred vendor permission grant.
    fun attemptApplies(recordedInstallTime: Long?, currentInstallTime: Long): Boolean =
        currentInstallTime > 0 && recordedInstallTime == currentInstallTime
}
