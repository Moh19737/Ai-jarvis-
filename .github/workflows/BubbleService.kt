package com.jarvis.assistant

import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import org.json.JSONObject
import java.util.Locale
import kotlin.math.hypot

/**
 * Foreground service. It owns two things:
 *  1. the round floating bubble that sits over every app while Jarvis is in the background
 *  2. the native speech recogniser, so Jarvis keeps hearing you while you use other apps
 */
class BubbleService : Service() {
    companion object {
        @Volatile var instance: BubbleService? = null
    }

    private val h = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private var bubble: BubbleView? = null
    private var sr: SpeechRecognizer? = null
    private var listening = false
    private var muted = false
    private var curState = ""

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onBind(i: Intent?): IBinder? = null
    override fun onStartCommand(i: Intent?, f: Int, id: Int) = START_STICKY

    override fun onCreate() {
        super.onCreate()
        instance = this
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val ch = "jarvis"
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(ch, "Jarvis", NotificationManager.IMPORTANCE_LOW))
        val pi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n: Notification = NotificationCompat.Builder(this, ch)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Jarvis is ready")
            .setContentText("Tap to open")
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) else startForeground(1, n)
        if (Bridge.wantListen) startRec()
    }

    override fun onDestroy() {
        instance = null
        removeBubble()
        sr?.destroy()
        sr = null
        super.onDestroy()
    }

    // ---------------------------------------------------------------- bubble

    fun setBubble(show: Boolean) { h.post { if (show) addBubble() else removeBubble() } }
    fun setState(s: String) { h.post { curState = s; bubble?.state = s } }

    private fun addBubble() {
        if (bubble != null || !Settings.canDrawOverlays(this)) return
        val s = dp(64)
        val p = WindowManager.LayoutParams(
            s, s, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        p.gravity = Gravity.TOP or Gravity.START
        p.x = resources.displayMetrics.widthPixels - s - dp(6)
        p.y = dp(260)
        val v = BubbleView(this)
        v.state = curState
        v.muted = muted
        touch(v, p)
        wm.addView(v, p)
        bubble = v
    }

    private fun removeBubble() {
        bubble?.let { try { wm.removeView(it) } catch (e: Exception) { } }
        bubble = null
    }

    private fun touch(v: BubbleView, p: WindowManager.LayoutParams) {
        var dx = 0f
        var dy = 0f
        var sx = 0
        var sy = 0
        var moved = false
        var long = false
        val lpress = Runnable {
            long = true
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            toggleMute()
        }
        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    dx = e.rawX; dy = e.rawY; sx = p.x; sy = p.y
                    moved = false; long = false
                    h.postDelayed(lpress, 650)
                }
                MotionEvent.ACTION_MOVE -> {
                    if (hypot(e.rawX - dx, e.rawY - dy) > dp(8)) { moved = true; h.removeCallbacks(lpress) }
                    if (moved) {
                        p.x = sx + (e.rawX - dx).toInt()
                        p.y = sy + (e.rawY - dy).toInt()
                        wm.updateViewLayout(v, p)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    h.removeCallbacks(lpress)
                    if (moved) snap(v, p) else if (!long && e.action == MotionEvent.ACTION_UP) openApp()
                }
            }
            true
        }
    }

    private fun snap(v: View, p: WindowManager.LayoutParams) {
        val w = resources.displayMetrics.widthPixels
        val target = if (p.x + p.width / 2 < w / 2) dp(6) else w - p.width - dp(6)
        ValueAnimator.ofInt(p.x, target).apply {
            duration = 220
            addUpdateListener {
                p.x = it.animatedValue as Int
                if (v.isAttachedToWindow) wm.updateViewLayout(v, p)
            }
            start()
        }
    }

    private fun openApp() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
    }

    private fun toggleMute() {
        muted = !muted
        bubble?.muted = muted
        Bridge.js("window.__setMute&&__setMute($muted)")
    }

    // ---------------------------------------------------------------- speech

    fun startRec() { h.post { muted = false; bubble?.muted = false; listening = true; begin() } }
    fun stopRec() { h.post { listening = false; sr?.cancel(); bubble?.level = 0f } }

    private fun begin() {
        if (!listening) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            listening = false
            Bridge.js("window.__nativeRec&&__nativeRec('error','service-not-allowed')")
            return
        }
        if (sr == null) {
            sr = SpeechRecognizer.createSpeechRecognizer(this)
            sr!!.setRecognitionListener(listener)
        }
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
        try { sr!!.startListening(i) } catch (e: Exception) { again(800) }
    }

    private fun again(ms: Long) { if (listening) h.postDelayed({ begin() }, ms) }

    private fun send(r: Bundle?, fin: Boolean) {
        val t = r?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
        if (t.isBlank()) return
        Bridge.js("window.__nativeRec&&__nativeRec('result'," + JSONObject.quote(t) + "," + fin + ")")
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(p: Bundle?) {}
        override fun onBeginningOfSpeech() { Bridge.js("window.__nativeRec&&__nativeRec('speechstart')") }
        override fun onRmsChanged(r: Float) { bubble?.level = ((r + 2f) / 12f).coerceIn(0f, 1f) }
        override fun onBufferReceived(b: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onError(e: Int) {
            bubble?.level = 0f
            when (e) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    listening = false
                    Bridge.js("window.__nativeRec&&__nativeRec('error','not-allowed')")
                }
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> { sr?.destroy(); sr = null; again(900) }
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER -> {
                    Bridge.js("window.__nativeRec&&__nativeRec('error','network')")
                    again(2000)
                }
                else -> again(250)
            }
        }
        override fun onResults(r: Bundle?) { send(r, true); again(250) }
        override fun onPartialResults(r: Bundle?) { send(r, false) }
        override fun onEvent(t: Int, b: Bundle?) {}
    }
}
