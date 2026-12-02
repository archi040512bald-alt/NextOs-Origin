package com.example.pixellauncher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import kotlin.math.min

/**
 * Живой предпросмотр анимации в настройках: мини-телефон, на котором по кругу играет
 * запуск → пауза → закрытие с текущими значениями ползунков.
 * При изменении ползунка цикл перезапускается (refresh()).
 */
class AnimPreviewView(ctx: Context) : View(ctx) {

    private enum class Phase { IDLE_A, OPEN, HOLD, CLOSE, IDLE_B }

    private val motion = LaunchMotion()
    private var phase = Phase.IDLE_A
    private var phaseStart = 0L
    private var holdMs = 450L
    private var running = false

    private val aspect = ctx.resources.displayMetrics.let { it.heightPixels.toFloat() / it.widthPixels }
    private val body = RectF()
    private val sr = RectF()
    private val from = RectF()
    private val tmp = RectF()
    private val clip = Path()
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1C1C22") }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val colors = intArrayOf(
        Color.parseColor("#4FC3F7"), Color.parseColor("#FF8A65"), Color.parseColor("#81C784"),
        Color.parseColor("#BA68C8"), Color.parseColor("#FFD54F"), Color.parseColor("#4DB6AC"),
        Color.parseColor("#F06292"), Color.parseColor("#7986CB")
    )
    private val ownIcon: Bitmap = makeIcon()

    private val restartRunnable = Runnable {
        if (running) restartCycle()
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            val el = (SystemClock.uptimeMillis() - phaseStart).toFloat()
            when (phase) {
                Phase.IDLE_A -> if (el >= 450f) {
                    loadParams()
                    motion.reset()
                    setPhase(Phase.OPEN)
                }
                Phase.OPEN -> {
                    val t = el * motion.speed
                    motion.updateOpen(t)
                    if (t >= motion.openTotal()) setPhase(Phase.HOLD)
                }
                Phase.HOLD -> if (el >= holdMs) {
                    motion.startClose(1f, -1f)
                    setPhase(Phase.CLOSE)
                }
                Phase.CLOSE -> {
                    val t = el * motion.speed
                    motion.updateClose(t)
                    if (t >= motion.closeTotal()) setPhase(Phase.IDLE_B)
                }
                Phase.IDLE_B -> if (el >= 650f) setPhase(Phase.IDLE_A)
            }
            invalidate()
            postOnAnimation(this)
        }
    }

    private fun setPhase(p: Phase) {
        phase = p
        phaseStart = SystemClock.uptimeMillis()
    }

    private fun loadParams() {
        val c = context
        motion.speed = Math.pow(2.0, (Prefs.getInt(c, Prefs.ANIM_SPEED, 50) - 50) / 50.0).toFloat()
        motion.heavy = Prefs.getInt(c, Prefs.ANIM_HEAVY, 0) / 100f
        motion.radiusK = Prefs.getInt(c, Prefs.ANIM_RADIUS, 50) / 50f
        motion.startW = Prefs.getInt(c, Prefs.ANIM_W, 56) / 100f
        motion.startH = Prefs.getInt(c, Prefs.ANIM_H, 31) / 100f
        motion.zoom = Prefs.getInt(c, Prefs.ANIM_ZOOM, 100) / 100f
        holdMs = Prefs.getInt(c, Prefs.ANIM_PAUSE, 0) * 10L + 450L
    }

    private fun restartCycle() {
        loadParams()
        motion.reset()
        setPhase(Phase.IDLE_A)
    }

    /** Вызывать при изменении любого ползунка: цикл начнётся заново с новыми значениями. */
    fun refresh() {
        removeCallbacks(restartRunnable)
        postDelayed(restartRunnable, 150)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        running = true
        restartCycle()
        postOnAnimation(tick)
    }

    override fun onDetachedFromWindow() {
        running = false
        removeCallbacks(tick)
        removeCallbacks(restartRunnable)
        super.onDetachedFromWindow()
    }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val w = MeasureSpec.getSize(wSpec)
        setMeasuredDimension(w, (w * 0.80f).toInt())
    }

    private fun makeIcon(): Bitmap {
        val s = 128
        val b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(
            0f, 0f, s.toFloat(), s.toFloat(),
            Color.parseColor("#4FC3F7"), Color.parseColor("#1E88E5"), Shader.TileMode.CLAMP
        )
        c.drawRoundRect(RectF(0f, 0f, s.toFloat(), s.toFloat()), s * 0.3f, s * 0.3f, p)
        p.shader = null
        p.color = Color.WHITE
        c.drawCircle(s / 2f, s / 2f, s * 0.22f, p)
        return b
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val phh0 = h * 0.9f
        val pw = min(phh0 / aspect, w * 0.5f)
        val ph = pw * aspect
        body.set((w - pw) / 2f, (h - ph) / 2f, (w + pw) / 2f, (h + ph) / 2f)
        c.drawRoundRect(body, pw * 0.14f, pw * 0.14f, bodyPaint)
        val bez = pw * 0.035f
        sr.set(body.left + bez, body.top + bez, body.right - bez, body.bottom - bez)
        val sw = sr.width()
        val sh = sr.height()

        c.save()
        clip.reset()
        clip.addRoundRect(sr, pw * 0.115f, pw * 0.115f, Path.Direction.CW)
        c.clipPath(clip)
        c.translate(sr.left, sr.top)

        // обои: свои (если выбраны) или градиент
        val wp = Backdrop.sharp
        tmp.set(0f, 0f, sw, sh)
        if (wp != null) {
            c.drawBitmap(wp, null, tmp, bmpPaint)
        } else {
            fill.shader = LinearGradient(
                0f, 0f, 0f, sh, Color.parseColor("#3B2F7A"), Color.parseColor("#D9712E"), Shader.TileMode.CLAMP
            )
            c.drawRect(tmp, fill)
            fill.shader = null
        }

        // сетка иконок 4 × 5; запускаемая — в колонке 2, строке 1
        val cellW = sw / 4f
        val s = cellW * 0.62f
        val rowStep = sh * 0.145f
        val top0 = sh * 0.07f
        val bmp = LaunchSource.icon ?: ownIcon
        for (row in 0 until 5) for (col in 0 until 4) {
            val x = col * cellW + (cellW - s) / 2f
            val y = top0 + row * rowStep
            if (col == 2 && row == 1) {
                from.set(x, y, x + s, y + s)
                tmp.set(x, y, x + s, y + s)
                c.drawBitmap(bmp, null, tmp, bmpPaint)
            } else {
                fill.color = colors[(row * 4 + col) % colors.size]
                tmp.set(x, y, x + s, y + s)
                c.drawRoundRect(tmp, s * 0.3f, s * 0.3f, fill)
            }
        }
        // док
        fill.color = Color.argb(70, 255, 255, 255)
        tmp.set(sw * 0.05f, sh * 0.855f, sw * 0.95f, sh * 0.975f)
        c.drawRoundRect(tmp, sh * 0.03f, sh * 0.03f, fill)
        for (col in 0 until 4) {
            val x = col * cellW + (cellW - s) / 2f
            fill.color = colors[(col + 3) % colors.size]
            tmp.set(x, sh * 0.875f, x + s, sh * 0.875f + s)
            c.drawRoundRect(tmp, s * 0.3f, s * 0.3f, fill)
        }

        // сама анимация
        if (phase == Phase.OPEN || phase == Phase.HOLD || phase == Phase.CLOSE) {
            motion.draw(c, from, sw, sh, bmp)
        }
        c.restore()
    }
}
