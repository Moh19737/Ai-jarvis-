package com.jarvis.assistant

import android.webkit.WebView

/** Shared state between the activity, the web page and the bubble service. */
object Bridge {
    @Volatile var web: WebView? = null
    @Volatile var wantListen = false
    @Volatile var onNeedService: (() -> Unit)? = null

    fun js(code: String) {
        val w = web ?: return
        w.post { w.evaluateJavascript(code, null) }
    }
}
