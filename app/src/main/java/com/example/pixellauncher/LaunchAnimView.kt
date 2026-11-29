package com.example.pixellauncher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import android.view.animation.PathInterpolator
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow

/**
 * Анимация запуска и закрытия приложения, снятая с референсного видео (покадровые замеры).
 *
 * ЗАПУСК: иконка «вспухает», затем появляется белая карточка и раскрывается на весь экран
 * (ширина быстрее высоты). ЗАКРЫТИЕ: карточка сжимается к иконке, иконка «пружинит».
 *
 * Настройки (из экрана «Анимации»):
 *  speed   — множитель скорости (0.5…2.0)
 *  heavy   — «тяжесть» 0…1: дольше раскачка, меньше стартовый рывок, длиннее затухание
 *  radiusK — множитель скругления карточки (0…2, 1 = как на референсе)
 *
 * Время считается по часам, а не через ValueAnimator, поэтому анимация не зависит от
 * системной настройки «Масштаб анимации».
 */
class LaunchAnimView(ctx: Context) : View(ctx) {

    private enum class Mode { NONE, OPEN, CLOSE }

    var speed = 1f
    var heavy = 0f
    var radiusK = 1f

    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val from = RectF()
    private val rect = RectF()
    private val dst = RectF()
    private val src = Rect()
    private var icon: Bitmap? = null

    private var mode = Mode.NONE
    private var startTime = 0L
    private var onEnd: (() -> Unit)? = null

    // состояние кадра
    private var ew = 0f            // прогресс по ширине: 0 — иконка, 1 — экран
    private var eh = 0f            // прогресс по высоте (отстаёт от ширины)
    private var cardVisible = false
    private var iconScale = 1f

    // с чего начинается закрытие: 1/-1 — с полного экрана, иначе — с текущего состояния карточки (отмена запуска)
    private var closeW = 1f
    private var closeH = -1f

    private var closeEase = PathInterpolator(0.3f, 0f, 0.2f, 1f)

    init {
        visibility = GONE
        isClickable = true // пока идёт анимация, касания не проходят к рабочему столу
    }

    val isShown2: Boolean get() = visibility == VISIBLE
    val running: Boolean get() = mode != Mode.NONE

    /** Идёт анимация запуска (приложение ещё не стартовало). */
    val opening: Boolean get() = mode == Mode.OPEN

    // длительности в «виртуальных» мс (до учёта скорости)
    private fun popMs() = 50f + 90f * heavy
    private fun cardMs() = 250f * (1f + 1.4f * heavy)
    private fun closeMs() = 280f * (1f + 0.8f * heavy)
    private fun settleMs() = 120f * (1f + heavy)

    private val tick = object : Runnable {
        override fun run() {
            if (mode == Mode.NONE) return
            val t = (SystemClock.uptimeMillis() - startTime).toFloat() * speed.coerceAtLeast(0.1f)
            val total = if (mode == Mode.OPEN) popMs() + cardMs() else closeMs() + settleMs()
            update(t)
            invalidate()
            if (t >= total) finish() else postOnAnimation(this)
        }
    }

    private fun begin(m: Mode, end: () -> Unit) {
        removeCallbacks(tick)
        mode = m
        onEnd = end
        if (m == Mode.CLOSE) {
            // тяжёлая анимация: медленный старт и длинный «хвост»
            closeEase = PathInterpolator(0.3f + 0.35f * heavy, 0f, 0.2f, 1f)
        }
        visibility = VISIBLE
        startTime = SystemClock.uptimeMillis()
        update(0f)
        invalidate()
        postOnAnimation(tick)
    }

    private fun finish() {
        val cb = onEnd
        onEnd = null
        mode = Mode.NONE
        cb?.invoke()
    }

    /** Запуск: из прямоугольника иконки (координаты экрана) на весь экран. */
    fun open(fromRect: RectF, bmp: Bitmap, onFull: () -> Unit) {
        from.set(fromRect)
        icon = bmp
        begin(Mode.OPEN, onFull)
    }

    /** Закрытие: с полного экрана обратно в прямоугольник иконки. */
    fun close(toRect: RectF, bmp: Bitmap?) {
        from.set(toRect)
        icon = bmp
        closeW = 1f
        closeH = -1f
        begin(Mode.CLOSE) { hide() }
    }

    /**
     * Отмена запуска (Home, «назад» или жест во время анимации): приложение НЕ стартует,
     * карточка возвращается в иконку с того места, где была.
     */
    fun cancelOpen() {
        if (mode != Mode.OPEN) return
        if (!cardVisible) { // карточки ещё нет, только «вспухшая» иконка
            hide()
            return
        }
        closeW = ew
        closeH = eh
        begin(Mode.CLOSE) { hide() } // begin обнуляет отложенный запуск приложения
    }

    fun hide() {
        removeCallbacks(tick)
        mode = Mode.NONE
        onEnd = null
        visibility = GONE
        cardVisible = false
        ew = 0f
        eh = 0f
        iconScale = 1f
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    private fun smooth(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** Состояние анимации на момент t (виртуальные мс от начала). */
    private fun update(t: Float) {
        val hv = heavy
        when (mode) {
            Mode.OPEN -> {
                val pop = popMs()
                if (t < pop) {
                    cardVisible = false
                    iconScale = 1f + (0.12f + 0.08f * hv) * (t / pop).pow(1f + hv)
                    ew = 0f
                    eh = 0f
                } else {
                    cardVisible = true
                    iconScale = 1f
                    val a = t - pop
                    val a2 = (a - 35f * hv).coerceAtLeast(0f) // тяжёлая: небольшая «раскачка» перед стартом
                    val tauW = 45f * (1f + 1.6f * hv)
                    val tauH = 70f * (1f + 2.2f * hv)
                    val e0w = 0.56f * (1f - 0.55f * hv)
                    val e0h = 0.31f * (1f - 0.60f * hv)
                    var w = 1f - (1f - e0w) * exp(-a2 / tauW)
                    var hh = 1f - (1f - e0h) * exp(-a2 / tauH)
                    val ct = cardMs()
                    val k = ((a - 0.8f * ct) / (0.2f * ct)).coerceIn(0f, 1f) // дотягиваем до 1 в конце
                    w = lerp(w, 1f, k)
                    hh = lerp(hh, 1f, k)
                    ew = w
                    eh = hh
                }
            }
            Mode.CLOSE -> {
                cardVisible = true
                val cm = closeMs()
                val v = (t / cm).coerceIn(0f, 1f)
                val k = 1f - closeEase.getInterpolation(v)
                ew = closeW * k
                eh = if (closeH < 0f) ew.pow(1.35f + 0.9f * hv) else closeH * k
                iconScale = if (t <= cm) 1f
                else {
                    val s = ((t - cm) / settleMs()).coerceIn(0f, 1f)
                    1f + (0.15f + 0.10f * hv) * (1f - s) * (1f - s)
                }
            }
            Mode.NONE -> Unit
        }
    }

    override fun onDraw(c: Canvas) {
        if (mode == Mode.NONE && !cardVisible) return
        val bmp = icon
        val w = width.toFloat()
        val h = height.toFloat()

        // фаза «вспухания» иконки перед появлением карточки
        if (!cardVisible) {
            if (bmp != null) {
                val s = from.width() * iconScale
                dst.set(
                    from.centerX() - s / 2f, from.centerY() - s / 2f,
                    from.centerX() + s / 2f, from.centerY() + s / 2f
                )
                src.set(0, 0, bmp.width, bmp.height)
                c.drawBitmap(bmp, src, dst, iconPaint)
            }
            return
        }

        // положение карточки: каждая сторона едет к краю экрана со своим прогрессом
        rect.set(
            lerp(from.left, 0f, ew), lerp(from.top, 0f, eh),
            lerp(from.right, w, ew), lerp(from.bottom, h, eh)
        )

        // скругление: у иконки ~30%, у карточки ~8.5% ширины экрана × настройка, у полного экрана — 0
        val iconR = from.width() * 0.30f
        val cardR = w * 0.085f * radiusK
        val r0 = lerp(iconR, cardR, (ew * 2f).coerceAtMost(1f))
        val radius = (r0 * (1f - smooth(0.92f, 1f, ew))).coerceAtMost(min(rect.width(), rect.height()) / 2f)
        c.drawRoundRect(rect, radius, radius, cardPaint)
        if (bmp == null) return
        src.set(0, 0, bmp.width, bmp.height)
        val cw = rect.width()

        // «призрак» иконки у верхнего края карточки (перетекание иконки в карточку и обратно)
        val ghostA = 1f - smooth(0.10f, 0.60f, ew)
        if (ghostA > 0f) {
            val gs: Float
            val gy: Float
            if (ew < 0.01f) {
                // карточка схлопнулась в иконку: «пружина» иконки вокруг её центра
                gs = cw * iconScale
                gy = rect.centerY()
            } else {
                gs = cw * (0.92f + 0.08f * (1f - ew).pow(3))
                gy = rect.top + gs / 2f + (cw - gs) / 2f
            }
            val gx = rect.centerX()
            dst.set(gx - gs / 2f, gy - gs / 2f, gx + gs / 2f, gy + gs / 2f)
            iconPaint.alpha = (255 * ghostA).toInt()
            c.drawBitmap(bmp, src, dst, iconPaint)
        }

        // логотип по центру: ~86% карточки у иконки → ~36% на весь экран
        val mainA = smooth(0.05f, 0.45f, ew)
        if (mainA > 0f) {
            val ls = cw * (0.36f + 0.5f * (1f - ew).pow(2))
            dst.set(
                rect.centerX() - ls / 2f, rect.centerY() - ls / 2f,
                rect.centerX() + ls / 2f, rect.centerY() + ls / 2f
            )
            iconPaint.alpha = (255 * mainA).toInt()
            c.drawBitmap(bmp, src, dst, iconPaint)
        }
        iconPaint.alpha = 255
    }
}
