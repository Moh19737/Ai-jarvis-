package com.jarvis.assistant

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.webkit.WebViewAssetLoader

class MainActivity : AppCompatActivity() {
    private lateinit var web: WebView
    private var askedOverlay = false

    private val req = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { afterPerms() }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        web = WebView(this)
        setContentView(web)

        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? =
                loader.shouldInterceptRequest(r.url)

            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                if (!r.isForMainFrame || r.url.host == "appassets.androidplatform.net") return false
                startActivity(Intent(Intent.ACTION_VIEW, r.url))
                return true
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(r: PermissionRequest) { runOnUiThread { r.grant(r.resources) } }
        }
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
        }
        web.addJavascriptInterface(JsBridge(), "AndroidBridge")
        Bridge.web = web
        Bridge.onNeedService = { runOnUiThread { askPerms() } }
        web.loadUrl("https://appassets.androidplatform.net/assets/index.html")

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { moveTaskToBack(true) }
        })
        askPerms()
    }

    private fun askPerms() {
        val need = mutableListOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        if (Build.VERSION.SDK_INT >= 33) need += Manifest.permission.POST_NOTIFICATIONS
        val miss = need.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (miss.isEmpty()) afterPerms() else req.launch(miss.toTypedArray())
    }

    private fun afterPerms() {
        if (!Settings.canDrawOverlays(this) && !askedOverlay) {
            askedOverlay = true
            AlertDialog.Builder(this)
                .setTitle("Floating bubble")
                .setMessage("Allow Jarvis to display over other apps, so its round bubble can float on top when you leave the app.")
                .setPositiveButton("Allow") { _, _ ->
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                }
                .setNegativeButton("Not now", null)
                .show()
        }
        startSvc()
    }

    private fun startSvc() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED && BubbleService.instance == null) {
            ContextCompat.startForegroundService(this, Intent(this, BubbleService::class.java))
        }
    }

    override fun onResume() { super.onResume(); startSvc() }
    override fun onStart() { super.onStart(); BubbleService.instance?.setBubble(false) }
    override fun onStop() { super.onStop(); BubbleService.instance?.setBubble(true) }

    override fun onDestroy() {
        if (Bridge.web === web) Bridge.web = null
        web.destroy()
        super.onDestroy()
    }
}

/** What the web page can call through window.AndroidBridge */
class JsBridge {
    @JavascriptInterface fun startListening() {
        Bridge.wantListen = true
        val s = BubbleService.instance
        if (s != null) s.startRec() else Bridge.onNeedService?.invoke()
    }
    @JavascriptInterface fun stopListening() {
        Bridge.wantListen = false
        BubbleService.instance?.stopRec()
    }
    @JavascriptInterface fun state(s: String) { BubbleService.instance?.setState(s) }
}
