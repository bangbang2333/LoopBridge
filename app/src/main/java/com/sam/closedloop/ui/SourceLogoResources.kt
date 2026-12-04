package com.sam.closedloop.ui

import androidx.annotation.DrawableRes
import com.sam.closedloop.R
import com.sam.closedloop.data.GlucoseSourceStore

/** Stable source branding that does not depend on which companion apps are installed. */
internal object SourceLogoResources {

    @DrawableRes
    fun forSource(sourceId: String): Int = when (sourceId) {
        GlucoseSourceStore.SILICON_Q_ID -> R.drawable.source_logo_silicon_q
        GlucoseSourceStore.SILICON_DYNAMIC_ID -> R.drawable.source_logo_silicon_dynamic
        GlucoseSourceStore.SILICON_HEALTH_ID -> R.drawable.source_logo_silicon_health
        GlucoseSourceStore.OMRON_DYNAMIC_ID -> R.drawable.source_logo_omron_dynamic
        GlucoseSourceStore.OUTAI_ID -> R.drawable.source_logo_outai
        GlucoseSourceStore.YUWELL_ID -> R.drawable.source_logo_yuwell
        GlucoseSourceStore.MICROTECH_ID -> R.drawable.source_logo_microtech
        GlucoseSourceStore.MICROTECH_DONGTAI_ID -> R.drawable.source_logo_microtech_dongtai
        GlucoseSourceStore.SANNUO_ID -> R.drawable.source_logo_sannuo
        GlucoseSourceStore.COFOE_OUTAI_ID -> R.drawable.source_logo_cofoe_outai
        GlucoseSourceStore.WONDFO_ID -> R.drawable.source_logo_wondfo
        GlucoseSourceStore.BEIWEN_ID -> R.drawable.source_logo_beiwen
        else -> R.drawable.ic_radio_signal
    }
}
