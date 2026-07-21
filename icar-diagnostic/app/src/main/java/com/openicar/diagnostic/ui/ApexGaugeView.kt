package com.openicar.diagnostic.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.util.AttributeSet
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import com.openicar.diagnostic.R

/**
 * A visible, themed ApexCharts radialBar gauge rendered in a WebView. The page
 * (`assets/gauges/gauge.html`) bundles apexcharts.min.js so it works offline, and
 * this view blocks all navigation — exactly like [GsapHeroView]/[ParticleOverlayView].
 *
 * Kotlin drives it one-way: [update] pushes the ring values (percent 0..100) and
 * [configure] relabels the rings, both via `evaluateJavascript` like the particle
 * overlay's `burst()`. Unlike that overlay this view IS the content — it is sized in
 * a layout and shown, not a pass-through overlay.
 */
@SuppressLint("SetJavaScriptEnabled")
class ApexGaugeView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : WebView(context, attrs, defStyleAttr) {

    private var ready = false
    private var pending: List<Double>? = null

    init {
        // Which bundled page to render, e.g. "gauges/gauge.html" (default) or
        // "gauges/special.html". Set via the app:pageAsset XML attribute.
        val pageAsset = context.obtainStyledAttributes(attrs, R.styleable.ApexGaugeView).run {
            val value = getString(R.styleable.ApexGaugeView_pageAsset)
            recycle()
            value?.takeIf { it.isNotBlank() } ?: "gauges/gauge.html"
        }
        settings.javaScriptEnabled = true
        setBackgroundColor(Color.TRANSPARENT)
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        // The page is a local asset; refuse to navigate anywhere else (no network).
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean = true

            override fun onPageFinished(view: WebView, url: String) {
                ready = true
                // Flush the most recent values that arrived before the page loaded.
                pending?.let { update(it) }
                pending = null
            }
        }
        if (!isInEditMode) {
            loadUrl("file:///android_asset/$pageAsset")
        }
    }

    /** Set the gauge ring values (percent 0..100). Buffered until the page is ready. */
    fun update(values: List<Double>) {
        if (!ready) {
            pending = values
            return
        }
        val array = values.joinToString(prefix = "[", postfix = "]") {
            // Clamp to the gauge's 0..100 range and keep JS number formatting stable.
            it.coerceIn(0.0, 100.0).let { v -> if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString() }
        }
        evaluateJavascript("update($array)", null)
    }

    /** Relabel the rings, e.g. listOf("RPM", "Throttle", "Coolant"). */
    fun configure(labels: List<String>) {
        val array = labels.joinToString(prefix = "[", postfix = "]") { "\"${it.replace("\"", "\\\"")}\"" }
        evaluateJavascript("configure($array)", null)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) onResume() else onPause()
    }
}
