package com.sam.closedloop.album.ui

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import java.io.File

/** The buttons belong to the viewport, never to the scrollable/zoomable document. */
@Composable
fun ReportImageNavigator(
    file: File,
    previousEnabled: Boolean,
    nextEnabled: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onDisplayed: () -> Unit,
    onFailure: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { BufferedReportView(it) },
            update = { view ->
                view.onDisplayed = { path -> if (path == file.absolutePath) onDisplayed() }
                view.onFailure = onFailure
                view.show(file)
            },
            onRelease = { it.dispose() },
        )
        ReportPageArrow(true, previousEnabled, onPrevious,
            Modifier.align(Alignment.CenterStart).padding(start = 12.dp), buttonSize = 44.dp)
        ReportPageArrow(false, nextEnabled, onNext,
            Modifier.align(Alignment.CenterEnd).padding(end = 12.dp), buttonSize = 44.dp)
    }
}

/** Keep the current original visible until the next original has a committed drawable frame. */
private class BufferedReportView(context: Context) : FrameLayout(context) {
    var onDisplayed: (String) -> Unit = {}
    var onFailure: () -> Unit = {}
    private var front = createViewer()
    private var back = createViewer()
    private var activePath: String? = null
    private var pendingPath: String? = null
    private var generation = 0L

    init {
        addView(front, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(back, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun createViewer() = WebView(context).apply {
        alpha = 0f
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        settings.javaScriptEnabled = false
        settings.allowContentAccess = false
        settings.allowFileAccess = true
        settings.blockNetworkLoads = true
        settings.cacheMode = WebSettings.LOAD_NO_CACHE
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
    }

    fun show(file: File) {
        val path = file.absolutePath
        if (pendingPath == path || (activePath == path && pendingPath == null)) return
        val ticket = ++generation
        back.stopLoading()
        if (activePath == path) {
            pendingPath = null
            post { if (ticket == generation) onDisplayed(path) }
            return
        }
        pendingPath = path
        val url = Uri.fromFile(file).toString()
        val target = back
        target.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, finishedUrl: String?) {
                if (ticket != generation || view !== back || finishedUrl != url || pendingPath != path) return
                view.postVisualStateCallback(ticket, object : WebView.VisualStateCallback() {
                    override fun onComplete(requestId: Long) {
                        if (requestId != generation || target !== back || pendingPath != path) return
                        // Metadata is updated only when its corresponding original is ready.
                        onDisplayed(path)
                        target.alpha = 1f
                        target.bringToFront()
                        front.alpha = 0f
                        val previous = front
                        front = target
                        back = previous
                        activePath = path
                        pendingPath = null
                    }
                })
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame && ticket == generation && view === back) {
                    pendingPath = null
                    onFailure()
                }
            }
        }
        target.loadUrl(url)
    }

    fun dispose() {
        generation++
        pendingPath = null
        onDisplayed = {}
        onFailure = {}
        removeAllViews()
        listOf(front, back).forEach { it.stopLoading(); it.destroy() }
    }
}
