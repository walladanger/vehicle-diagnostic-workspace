package com.openicar.diagnostic.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.util.AttributeSet
import android.view.MotionEvent
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient

/**
 * Animated home-screen hero banner, rendered by GSAP inside a WebView.
 *
 * The scene lives in `assets/hero/hero.html` next to a bundled copy of GSAP core
 * (`assets/hero/gsap.min.js`), so it needs no network access and works offline.
 * The banner is purely decorative: touches fall through to the surrounding
 * ScrollView, and the animation pauses whenever the view leaves the screen so it
 * costs nothing in the background.
 */
@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
class GsapHeroView @JvmOverloads constructor(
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
            loadUrl("file:///android_asset/hero/hero.html")
        }
    }

    /** Decorative only — never swallow touches, so the page keeps scrolling normally. */
    override fun onTouchEvent(event: MotionEvent): Boolean = false

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) onResume() else onPause()
    }
}
