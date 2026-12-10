package com.jarvis.assistant

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import androidx.core.graphics.ColorUtils
import kotlin.math.cos
import kotlin.math.sin

/** A small round Siri-style orb: swirling colour blobs clipped to a perfect circle. */
class BubbleView(c: Context) : View(c) {
    var state = ""
    var level = 0f
    var muted = false

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val t0 = System.nanoTime()
    private var sm = 0f
    private var ca = 0xFF35B6FF.toInt()
    private var cb = 0xFF8A5CFF.toInt()

    override fun onDraw(canvas: Canvas) {
        val t = (System.nanoTime() - t0) / 1e9f
        val w = width.toFloat()
        val cx = w / 2f
        val cy = height / 2f

        val ta: Int
        val tb: Int
        when {
            muted -> { ta = 0xFF7A8794.toInt(); tb = 0xFF4A5560.toInt() }
            state == "speak" -> { ta = 0xFFFFA23A.toInt(); tb = 0xFFFF4F9A.toInt() }
            state == "think" -> { ta = 0xFFFFFFFF.toInt(); tb = 0xFFB48CFF.toInt() }
            else -> { ta = 0xFF35B6FF.toInt(); tb = 0xFF8A5CFF.toInt() }
        }
        ca = ColorUtils.blendARGB(ca, ta, 0.08f)
        cb = ColorUtils.blendARGB(cb, tb, 0.08f)

        val target = if (state == "speak") 0.35f + 0.3f * (sin(t * 7f) * 0.5f + 0.5f) else level
        sm += (target - sm) * 0.25f
        val sp = when (state) { "think" -> 3.2f; "speak" -> 1.8f; else -> 1f }
        val r = w * 0.36f * (1f + sm * 0.22f + 0.03f * sin(t * 1.5f))

        // soft glow (round)
        p.xfermode = null
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(
            cx, cy, w * 0.5f,
            intArrayOf(ColorUtils.setAlphaComponent(ca, (70 + sm * 90).toInt().coerceIn(0, 255)), ColorUtils.setAlphaComponent(ca, 0)),
            floatArrayOf(0.55f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, w * 0.5f, p)

        // body: everything below is clipped to a circle
        canvas.save()
        path.reset()
        path.addCircle(cx, cy, r, Path.Direction.CW)
        canvas.clipPath(path)
        p.shader = null
        p.color = 0xFF08142A.toInt()
        canvas.drawRect(0f, 0f, w, height.toFloat(), p)
        p.xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
        val cs = intArrayOf(ca, cb, 0xFFFFFFFF.toInt(), ca)
        for (i in 0 until 4) {
            val an = t * sp * (0.6f + i * 0.25f) * (if (i % 2 == 1) -1f else 1f) + i * 1.7f
            val rr = r * (0.35f + 0.18f * sin(t * sp * 0.7f + i))
            val bx = cx + cos(an) * rr
            val by = cy + sin(an * 1.1f) * rr
            val br = r * (0.8f + sm * 0.3f)
            val c0 = ColorUtils.setAlphaComponent(cs[i], if (i == 2) 120 else 210)
            p.shader = RadialGradient(bx, by, br, intArrayOf(c0, ColorUtils.setAlphaComponent(cs[i], 0)), null, Shader.TileMode.CLAMP)
            canvas.drawCircle(bx, by, br, p)
        }
        canvas.restore()

        // rim highlight
        p.shader = null
        p.xfermode = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2f
        p.color = 0x59FFFFFF
        canvas.drawCircle(cx, cy, r - 1f, p)
        p.style = Paint.Style.FILL

        postInvalidateOnAnimation()
    }
}
