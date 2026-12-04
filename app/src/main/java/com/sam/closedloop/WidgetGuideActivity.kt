package com.sam.closedloop

import android.os.Bundle
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnLayout
import androidx.core.view.updatePadding
import com.sam.closedloop.databinding.ActivityWidgetGuideBinding
import com.sam.closedloop.widget.GlucoseWidgetKind
import com.sam.closedloop.widget.GlucoseWidgetUpdater

class WidgetGuideActivity : AppCompatActivity() {
    private lateinit var binding: ActivityWidgetGuideBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (redirectIfFormallyRestricted(this)) return
        binding = ActivityWidgetGuideBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applySystemInsets()

        binding.backButton.setOnClickListener { finish() }
        showPreview(binding.compactPreview, GlucoseWidgetKind.COMPACT)
        showPreview(binding.widePreview, GlucoseWidgetKind.WIDE)
    }

    private fun showPreview(container: FrameLayout, kind: GlucoseWidgetKind) {
        val preview = GlucoseWidgetUpdater.previewViews(this, kind)
        val view = preview.apply(applicationContext, container)
        container.removeAllViews()
        if (kind == GlucoseWidgetKind.WIDE) {
            val density = resources.displayMetrics.density
            val logicalWidth = (WIDE_PREVIEW_WIDTH_DP * density).toInt()
            val logicalHeight = (WIDE_PREVIEW_HEIGHT_DP * density).toInt()
            container.addView(view, FrameLayout.LayoutParams(logicalWidth, logicalHeight))
            container.doOnLayout {
                val scale = minOf(
                    container.width.toFloat() / logicalWidth,
                    container.height.toFloat() / logicalHeight
                )
                view.pivotX = 0f
                view.pivotY = 0f
                view.scaleX = scale
                view.scaleY = scale
                view.translationX = (container.width - logicalWidth * scale) / 2f
                view.translationY = (container.height - logicalHeight * scale) / 2f
            }
        } else {
            container.addView(
                view,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }
    }

    private fun applySystemInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }
    }

    private companion object {
        const val WIDE_PREVIEW_WIDTH_DP = 390
        const val WIDE_PREVIEW_HEIGHT_DP = 145
    }
}
