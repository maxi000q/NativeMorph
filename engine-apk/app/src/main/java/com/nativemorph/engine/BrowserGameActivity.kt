package com.nativemorph.engine

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.nativemorph.engine.core.Prefs
import com.nativemorph.engine.overlay.ControlOverlay
import com.nativemorph.engine.ui.IconGlyphs
import com.nativemorph.engine.ui.Icons
import com.nativemorph.engine.ui.Ui
import com.nativemorph.engine.ui.XmbSounds

class BrowserGameActivity : android.app.Activity() {
    companion object {
        fun launch(ctx: Context) {
            ctx.startActivity(Intent(ctx, BrowserGameActivity::class.java))
        }
    }

    private lateinit var web: WebView
    private lateinit var overlay: ControlOverlay
    private lateinit var urlBar: LinearLayout
    private lateinit var urlInput: EditText
    private lateinit var zoomLabel: TextView
    private lateinit var chromeRoot: FrameLayout
    private var pageZoomPct = 100

    // HTML5 fullscreen view requested by the page (video players, canvas
    // games that switch to fullscreen before starting). The overlay stays
    // on top of it so the on-screen controls never disappear.
    private var fullView: View? = null
    private var fullCallback: WebChromeClient.CustomViewCallback? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        chromeRoot = root

        web = WebView(this).apply {
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                mediaPlaybackRequiresUserGesture = false
                loadWithOverviewMode = true
                useWideViewPort = true
                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false
                cacheMode = WebSettings.LOAD_DEFAULT
                mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                // keep pop-ups and window.open() inside this same WebView so
                // sites that start the game in a new window still load
                setSupportMultipleWindows(false)
                javaScriptCanOpenWindowsAutomatically = true
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?,
                ): Boolean = false

                override fun onPageFinished(view: WebView?, url: String?) {
                    if (url != null && url.startsWith("http")) {
                        Prefs.setBrowserHome(this@BrowserGameActivity, url)
                    }
                    view?.evaluateJavascript(
                        "(function(){" +
                            "function fix(f){try{" +
                            "f.setAttribute('allowfullscreen','');" +
                            "f.setAttribute('allow','fullscreen;autoplay;gamepad *;accelerometer;gyroscope;clipboard-write')" +
                            "}catch(e){}}" +
                            "document.querySelectorAll('iframe').forEach(fix);" +
                            "try{new MutationObserver(function(){" +
                            "document.querySelectorAll('iframe').forEach(fix)" +
                            "}).observe(document.documentElement," +
                            "{childList:true,subtree:true})}catch(e){}" +
                            "})();",
                        null,
                    )
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onShowCustomView(
                    view: View,
                    callback: CustomViewCallback,
                ) {
                    if (fullView != null) {
                        callback.onCustomViewHidden()
                        return
                    }
                    fullView = view
                    fullCallback = callback
                    hideUrlBar()
                    root.addView(
                        view,
                        FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT),
                    )
                    root.bringChildToFront(this@BrowserGameActivity.overlay)
                    this@BrowserGameActivity.overlay.visibility = View.VISIBLE
                    this@BrowserGameActivity.overlay.retarget(view)
                    root.post {
                        root.bringChildToFront(this@BrowserGameActivity.overlay)
                    }
                }

                override fun onHideCustomView() {
                    val v = fullView ?: return
                    fullView = null
                    fullCallback = null
                    root.removeView(v)
                    root.bringChildToFront(this@BrowserGameActivity.overlay)
                    this@BrowserGameActivity.overlay.retarget(web)
                }
            }
            setBackgroundColor(Color.BLACK)
        }
        root.addView(web, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT))

        overlay = ControlOverlay(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT)
        }
        root.addView(overlay)

        urlBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(16f), Ui.dp(16f), Ui.dp(16f), Ui.dp(14f))
            background = GradientDrawable().apply {
                setColor(0xF2050812.toInt())
                cornerRadius = Ui.dp(14f).toFloat()
                setStroke(1, 0x33FFFFFF.toInt())
            }
            visibility = View.GONE
        }
        val barTitle = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        barTitle.addView(
            Icons.icon(this, IconGlyphs.GLOBE, 18f, 0xFF9C86FF.toInt()),
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = Ui.dp(8f) }
        )
        barTitle.addView(TextView(this).apply {
            text = "Play a browser game"
            setTextColor(0xFFEDF0F7.toInt())
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        barTitle.addView(iconBtn(IconGlyphs.CLOSE) { hideUrlBar() })
        urlBar.addView(barTitle)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(10f), 0, 0)
        }
        urlInput = EditText(this).apply {
            hint = "https://example.com/game"
            setHintTextColor(0x809AA3B5.toInt())
            setTextColor(0xFFEDF0F7.toInt())
            textSize = 14f
            setSingleLine()
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_GO
            background = GradientDrawable().apply {
                setColor(0x1AFFFFFF.toInt())
                cornerRadius = Ui.dp(10f).toFloat()
                setStroke(1, 0x33FFFFFF.toInt())
            }
            setPadding(Ui.dp(12f), Ui.dp(10f), Ui.dp(12f), Ui.dp(10f))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_GO) {
                    go(); true
                } else false
            }
        }
        row.addView(urlInput)
        val goBtn = Button(this).apply {
            text = "Go"
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Ui.color(this@BrowserGameActivity, R.color.accent))
                cornerRadius = Ui.dp(10f).toFloat()
            }
            setOnClickListener { go() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = Ui.dp(8f) }
        }
        row.addView(goBtn)
        urlBar.addView(row)

        val zoomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(12f), 0, 0)
        }
        zoomRow.addView(TextView(this).apply {
            text = "Browser UI zoom"
            setTextColor(0xFF9AA3B5.toInt())
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val zoomOut = iconBtn(IconGlyphs.ZOOM_OUT) { adjustZoom(-10) }
        zoomLabel = TextView(this).apply {
            text = "100%"
            setTextColor(0xFFEDF0F7.toInt())
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                Ui.dp(52f), LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        val zoomIn = iconBtn(IconGlyphs.ZOOM_IN) { adjustZoom(+10) }
        zoomRow.addView(zoomOut)
        zoomRow.addView(zoomLabel)
        zoomRow.addView(zoomIn)
        urlBar.addView(zoomRow)

        val tips = TextView(this).apply {
            text = "The on-screen controls work inside the page: buttons send key " +
                "events, sticks move/camera, the mouse handle gives you a cursor. " +
                "Zoom is also pinch on the page itself."
            setTextColor(0x809AA3B5.toInt())
            textSize = 11f
            setPadding(0, Ui.dp(10f), 0, 0)
        }
        urlBar.addView(tips)

        root.addView(urlBar, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP).apply {
            marginStart = Ui.dp(18f); marginEnd = Ui.dp(18f); topMargin = Ui.dp(14f)
        })

        setContentView(root)

        overlay.attachToView(this, web)
        showUrlBar()

        val home = Prefs.browserHome(this)
        if (home.isNotEmpty()) {
            urlInput.setText(home)
            web.loadUrl(home)
        } else {
            web.loadData(
                "<html><body style=\"margin:0;background:#05070d;color:#9aa3b5;" +
                    "font:14px/1.6 system-ui;display:flex;align-items:center;" +
                    "justify-content:center;height:100vh;text-align:center\">" +
                    "<div>Type a game site address above and press Go.<br>" +
                    "The on-screen pad, sticks and mouse handle work on the page.</div>" +
                    "</body></html>",
                "text/html", "utf-8",
            )
        }
    }

    private fun iconBtn(glyph: String, onClick: () -> Unit): TextView =
        Icons.icon(this, glyph, 17f, 0xFFEDF0F7.toInt()).apply {
            val pad = Ui.dp(9f)
            setPadding(pad, pad, pad, pad)
            isClickable = true
            background = GradientDrawable().apply {
                setColor(0x26FFFFFF.toInt())
                cornerRadius = Ui.dp(10f).toFloat()
            }
            setOnClickListener { onClick() }
        }

    @SuppressLint("ClickableViewAccessibility")
    private fun showUrlBar() {
        exitFullScreen()
        urlBar.visibility = View.VISIBLE
        overlay.visibility = View.GONE
        val home = Prefs.browserHome(this)
        if (urlInput.text.isNullOrBlank() && home.isNotEmpty()) urlInput.setText(home)
        urlInput.requestFocus()
        urlInput.setSelection(urlInput.text?.length ?: 0)
        val imm = getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
        imm.showSoftInput(urlInput, 0)
    }

    private fun hideUrlBar() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
        imm.hideSoftInputFromWindow(urlInput.windowToken, 0)
        urlBar.visibility = View.GONE
        overlay.visibility = View.VISIBLE
        // the page needs focus now, or hardware keys / synthetic key events
        // from the overlay never reach it
        web.isFocusable = true
        web.isFocusableInTouchMode = true
        web.requestFocus()
    }

    private fun go() {
        var url = urlInput.text.toString().trim()
        if (url.isEmpty()) return
        if (!url.startsWith("http://") && !url.startsWith("https://"))
            url = "https://$url"
        XmbSounds.confirm()
        Prefs.setBrowserHome(this, url)
        web.loadUrl(url)
        hideUrlBar()
    }

    private fun adjustZoom(delta: Int) {
        pageZoomPct = (pageZoomPct + delta).coerceIn(50, 200)
        web.settings.textZoom = pageZoomPct
        zoomLabel.text = "$pageZoomPct%"
        XmbSounds.move()
    }

    private fun exitFullScreen() {
        val v = fullView ?: return
        val cb = fullCallback
        fullView = null
        fullCallback = null
        chromeRoot.removeView(v)
        overlay.retarget(web)
        cb?.onCustomViewHidden()
    }

    fun reloadPage() = web.reload()

    fun goBackPage() {
        if (web.canGoBack()) web.goBack()
    }

    fun openUrlBar() = showUrlBar()

    override fun dispatchKeyEvent(ev: KeyEvent): Boolean {
        if (urlBar.visibility != View.VISIBLE &&
            ev.keyCode != KeyEvent.KEYCODE_BACK &&
            ev.keyCode != KeyEvent.KEYCODE_VOLUME_UP &&
            ev.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN
        ) {
            val target: View = fullView ?: web
            if (target.dispatchKeyEvent(ev)) return true
        }
        return super.dispatchKeyEvent(ev)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (fullView != null) {
                exitFullScreen()
                return true
            }
            if (urlBar.visibility == View.VISIBLE) {
                hideUrlBar()
                return true
            }
            if (web.canGoBack()) {
                web.goBack()
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onPause() {
        web.onPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        web.onResume()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        overlay.onRecordPermissionResult(requestCode, grantResults)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 9102) {
            overlay.onRecordProjectionResult(resultCode, data)
        }
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }
}
