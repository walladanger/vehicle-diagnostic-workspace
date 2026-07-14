package com.openicar.diagnostic.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient

/**
 * Full-screen, fully transparent WebView that fires GSAP Physics2D particle
 * bursts when buttons are pressed. Lives as the LAST child of a screen's root
 * FrameLayout so the burst renders on top of everything, while every touch
 * falls straight through to the views underneath.
 *
 * The page (`assets/hero/particles.html`) bundles GSAP core + Physics2DPlugin,
 * so it works offline; call [burst] with view-pixel coordinates to fire.
 */
@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
class ParticleOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : WebView(context, attrs, defStyleAttr) {

    init {
        settings.javaScriptEnabled = true
        setBackgroundColor(Color.TRANSPARENT)
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        isFocusable = false
        isFocusableInTouchMode = false
        // The page is a local asset; refuse to navigate anywhere else.
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean = true
        }
        if (!isInEditMode) {
            loadUrl("file:///android_asset/hero/particles.html")
        }
    }

    private var lastTouchX = -1f
    private var lastTouchY = -1f

    /**
     * Wire [view] so a click fires a burst from under the finger, then runs
     * [action]. Clicks that navigate away keep the default [delayMs] so the
     * burst is visible before the next screen opens; pass 0 for buttons that
     * stay on the page.
     */
    fun wireClick(view: View, delayMs: Long = 250L, action: () -> Unit) {
        view.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                lastTouchX = event.rawX
                lastTouchY = event.rawY
            }
            false // never consume — clicks and scrolling behave exactly as before
        }
        view.setOnClickListener {
            burstAt(view)
            if (delayMs > 0) view.postDelayed(action, delayMs) else action()
        }
    }

    /** Fire the burst at the last touch point, or the view's centre for key presses. */
    private fun burstAt(view: View) {
        val overlay = IntArray(2)
        getLocationOnScreen(overlay)
        if (lastTouchX >= 0f) {
            burst(lastTouchX - overlay[0], lastTouchY - overlay[1])
        } else {
            val loc = IntArray(2)
            view.getLocationOnScreen(loc)
            burst(
                loc[0] + view.width / 2f - overlay[0],
                loc[1] + view.height / 2f - overlay[1]
            )
        }
    }

    /** Fire a particle burst at [x],[y] given in this view's pixel coordinates. */
    fun burst(x: Float, y: Float) {
        val density = resources.displayMetrics.density
        val cssX = x / density
        val cssY = y / density
        evaluateJavascript("burst($cssX, $cssY)", null)
    }

    /** Purely visual — never intercept touches meant for the screen below. */
    override fun onTouchEvent(event: MotionEvent): Boolean = false

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) onResume() else onPause()
    }
}
